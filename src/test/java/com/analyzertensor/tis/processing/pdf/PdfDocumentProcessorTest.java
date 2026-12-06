package com.analyzertensor.tis.processing.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.ingestion.TestFileFixtures;
import com.analyzertensor.tis.ingestion.config.StorageProperties;
import com.analyzertensor.tis.ingestion.storage.LocalFileStorageService;
import com.analyzertensor.tis.processing.config.ProcessingProperties;
import com.analyzertensor.tis.processing.model.DocumentProcessingRequest;
import com.analyzertensor.tis.processing.model.DocumentProcessingResult;
import com.analyzertensor.tis.processing.model.NormalizedContentSegment;
import com.analyzertensor.tis.processing.ocr.OcrDocumentProcessor;
import com.analyzertensor.tis.processing.ocr.OcrEngine;
import com.analyzertensor.tis.processing.ocr.OcrRecognitionResult;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PdfDocumentProcessorTest {

    @TempDir
    Path tempDir;

    private LocalFileStorageService storageService;
    private OcrEngine ocrEngine;
    private PdfDocumentProcessor processor;

    @BeforeEach
    void setUp() {
        StorageProperties storageProps = new StorageProperties();
        storageProps.setBasePath(tempDir.toString());
        storageService = new LocalFileStorageService(storageProps);

        ocrEngine = mock(OcrEngine.class);
        ProcessingProperties processingProps = new ProcessingProperties();
        processingProps.getPdf().setMinDigitalCharsPerPage(30);
        processingProps.getPdf().setOcrDpi(100);

        processor = new PdfDocumentProcessor(
                storageService,
                new PdfTableDetector(),
                new OcrDocumentProcessor(ocrEngine),
                processingProps
        );
    }

    @Test
    void extractsMultiPageDigitalPdfWithTablesHeadingsAndLayout() throws Exception {
        DocumentProcessingRequest req = store("multi.pdf", TestFileFixtures.multiPageDigitalPdfWithTable());

        DocumentProcessingResult result = processor.process(req);

        assertThat(result.status()).isEqualTo(DocumentProcessingStatus.PROCESSED);
        assertThat(result.pageCount()).isEqualTo(2);
        assertThat(result.segments()).isNotEmpty();
        assertThat(result.segments()).anyMatch(s ->
                s.pageNumber() == 1 && s.contentType() == ContentKind.HEADING
                        && s.extractedText().contains("GENERAL REQUIREMENTS"));
        assertThat(result.segments()).anyMatch(s ->
                s.pageNumber() == 1 && s.contentType() == ContentKind.TABLE
                        && s.extractedText().contains("Design Pressure")
                        && s.extractedText().contains("16 bar"));
        assertThat(result.segments()).anyMatch(s ->
                s.pageNumber() == 2 && s.extractedText().contains("sixteen weeks"));
        verifyNoInteractions(ocrEngine);
    }

    @Test
    void routesScannedOnlyPdfToOcrAndPreservesConfidence() throws Exception {
        when(ocrEngine.recognize(any(), any())).thenReturn(
                OcrRecognitionResult.success("Scanned pump schedule OCR text", new BigDecimal("0.9150")));

        DocumentProcessingRequest req = store("scanned.pdf", TestFileFixtures.scannedOnlyPdf());
        DocumentProcessingResult result = processor.process(req);

        assertThat(result.status()).isEqualTo(DocumentProcessingStatus.PROCESSED);
        assertThat(result.pageCount()).isEqualTo(1);
        assertThat(result.segments()).hasSize(1);
        NormalizedContentSegment seg = result.segments().get(0);
        assertThat(seg.extractionMethod()).isEqualTo(ExtractionMethod.PDF_PAGE_OCR);
        assertThat(seg.processingStatus()).isEqualTo(SegmentProcessingStatus.EXTRACTED);
        assertThat(seg.extractedText()).isEqualTo("Scanned pump schedule OCR text");
        assertThat(seg.confidence()).isEqualByComparingTo("0.9150");
        verify(ocrEngine, times(1)).recognize(any(), any());
    }

    @Test
    void handlesMixedDigitalAndScannedPagesSelectively() throws Exception {
        when(ocrEngine.recognize(any(), any())).thenReturn(
                OcrRecognitionResult.success("Scanned Page 2 Datasheet", new BigDecimal("0.8800")));

        DocumentProcessingRequest req = store("mixed.pdf", TestFileFixtures.mixedDigitalAndScannedPdf());
        DocumentProcessingResult result = processor.process(req);

        assertThat(result.status()).isEqualTo(DocumentProcessingStatus.PROCESSED);
        assertThat(result.pageCount()).isEqualTo(2);
        assertThat(result.segments()).anyMatch(s ->
                s.pageNumber() == 1
                        && s.extractionMethod() == ExtractionMethod.PDFBOX_TEXT
                        && s.extractedText().contains("Page 1 digital content"));
        assertThat(result.segments()).anyMatch(s ->
                s.pageNumber() == 2
                        && s.extractionMethod() == ExtractionMethod.PDF_PAGE_OCR
                        && s.extractedText().contains("Scanned Page 2 Datasheet"));
        verify(ocrEngine, times(1)).recognize(any(), any());
    }

    @Test
    void returnsFailedStatusForCorruptEmptyAndEncryptedPdfs() throws Exception {
        DocumentProcessingResult corrupt = processor.process(store("corrupt.pdf", TestFileFixtures.corruptPdf()));
        assertThat(corrupt.status()).isEqualTo(DocumentProcessingStatus.FAILED);
        assertThat(corrupt.errorSummary()).containsIgnoringCase("Corrupt");

        DocumentProcessingResult emptyBytes = processor.process(store("empty.pdf", new byte[0]));
        assertThat(emptyBytes.status()).isEqualTo(DocumentProcessingStatus.FAILED);

        DocumentProcessingResult zeroPage = processor.process(store("zeropage.pdf", TestFileFixtures.zeroPagePdf()));
        assertThat(zeroPage.status()).isEqualTo(DocumentProcessingStatus.FAILED);
        assertThat(zeroPage.errorSummary()).containsIgnoringCase("zero pages");

        DocumentProcessingResult encrypted = processor.process(store("encrypted.pdf", TestFileFixtures.encryptedPdf()));
        assertThat(encrypted.status()).isEqualTo(DocumentProcessingStatus.FAILED);
        assertThat(encrypted.errorSummary()).containsIgnoringCase("encrypted");
    }

    private DocumentProcessingRequest store(String name, byte[] bytes) {
        UUID tenderId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();
        String key = storageService.store(tenderId, docId, "pdf", bytes);
        return new DocumentProcessingRequest(tenderId, docId, name, "pdf", key);
    }
}

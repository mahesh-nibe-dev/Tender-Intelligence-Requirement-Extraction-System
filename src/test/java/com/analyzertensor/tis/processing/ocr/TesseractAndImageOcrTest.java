package com.analyzertensor.tis.processing.ocr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.ingestion.TestFileFixtures;
import com.analyzertensor.tis.ingestion.config.StorageProperties;
import com.analyzertensor.tis.ingestion.storage.LocalFileStorageService;
import com.analyzertensor.tis.processing.config.ProcessingProperties;
import com.analyzertensor.tis.processing.image.ImageDocumentProcessor;
import com.analyzertensor.tis.processing.model.DocumentProcessingRequest;
import com.analyzertensor.tis.processing.model.DocumentProcessingResult;
import com.analyzertensor.tis.processing.model.NormalizedContentSegment;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TesseractAndImageOcrTest {

    @TempDir
    Path tempDir;

    private LocalFileStorageService storageService;

    @BeforeEach
    void setUp() {
        StorageProperties storageProps = new StorageProperties();
        storageProps.setBasePath(tempDir.toString());
        storageService = new LocalFileStorageService(storageProps);
    }

    @Test
    void handlesUnavailableTesseractExecutableWithoutFabricatingText() {
        ProcessingProperties props = new ProcessingProperties();
        props.getOcr().setEnabled(true);
        props.getOcr().setTesseractCommand("nonexistent-tesseract-binary-xyz");

        TesseractOcrEngine engine = new TesseractOcrEngine(props);
        assertThat(engine.isAvailable()).isFalse();

        BufferedImage img = new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB);
        OcrRecognitionResult result = engine.recognize(
                img, new OcrContext(UUID.randomUUID(), 1, "scan.png"));

        assertThat(result.status()).isEqualTo(OcrRecognitionResult.Status.UNAVAILABLE);
        assertThat(result.text()).isEmpty();
        assertThat(result.errorMessage()).contains("unavailable");
    }

    @Test
    void parsesTesseractTsvOutputAndComputesAverageConfidence() {
        ProcessingProperties props = new ProcessingProperties();
        TesseractOcrEngine engine = new TesseractOcrEngine(props);

        String sampleTsv = """
                level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext
                5\t1\t1\t1\t1\t1\t10\t10\t40\t12\t90\tPump
                5\t1\t1\t1\t1\t2\t55\t10\t40\t12\t80\tData
                5\t1\t1\t1\t2\t1\t10\t30\t40\t12\t100\tSheet
                """;

        OcrRecognitionResult parsed = engine.parseTsvOutput(sampleTsv);
        assertThat(parsed.status()).isEqualTo(OcrRecognitionResult.Status.SUCCESS);
        assertThat(parsed.text()).isEqualTo("Pump Data\nSheet");
        assertThat(parsed.confidence()).isEqualByComparingTo("0.9000");
    }

    @Test
    void imageProcessorCapturesOcrSuccessAndOcrFailureGracefully() throws Exception {
        OcrEngine stubEngine = mock(OcrEngine.class);
        ImageDocumentProcessor processor = new ImageDocumentProcessor(storageService, new OcrDocumentProcessor(stubEngine));

        UUID tenderId = UUID.randomUUID();
        UUID pngDocId = UUID.randomUUID();
        String pngKey = storageService.store(tenderId, pngDocId, "png", TestFileFixtures.validPng(0x102030));

        when(stubEngine.recognize(any(), any())).thenReturn(
                OcrRecognitionResult.success("Motor Rating 55 kW", new BigDecimal("0.9400")));

        DocumentProcessingResult okResult = processor.process(
                new DocumentProcessingRequest(tenderId, pngDocId, "nameplate.png", "png", pngKey));

        assertThat(okResult.status()).isEqualTo(DocumentProcessingStatus.PROCESSED);
        NormalizedContentSegment seg = okResult.segments().get(0);
        assertThat(seg.extractionMethod()).isEqualTo(ExtractionMethod.IMAGE_OCR);
        assertThat(seg.extractedText()).isEqualTo("Motor Rating 55 kW");
        assertThat(seg.confidence()).isEqualByComparingTo("0.9400");

        when(stubEngine.recognize(any(), any())).thenReturn(
                OcrRecognitionResult.failed("OCR process crashed"));

        DocumentProcessingResult failResult = processor.process(
                new DocumentProcessingRequest(tenderId, pngDocId, "nameplate.png", "png", pngKey));

        assertThat(failResult.status()).isEqualTo(DocumentProcessingStatus.PARTIAL_SUCCESS);
        assertThat(failResult.segments().get(0).processingStatus()).isEqualTo(SegmentProcessingStatus.OCR_FAILED);
        assertThat(failResult.segments().get(0).extractedText()).isEmpty();
        assertThat(failResult.errorSummary()).contains("OCR process crashed");
    }
}

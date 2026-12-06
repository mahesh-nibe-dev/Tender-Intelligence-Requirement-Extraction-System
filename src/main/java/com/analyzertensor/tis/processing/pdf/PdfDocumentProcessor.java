package com.analyzertensor.tis.processing.pdf;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.ingestion.storage.FileStorageService;
import com.analyzertensor.tis.processing.DocumentProcessor;
import com.analyzertensor.tis.processing.config.ProcessingProperties;
import com.analyzertensor.tis.processing.model.DocumentProcessingRequest;
import com.analyzertensor.tis.processing.model.DocumentProcessingResult;
import com.analyzertensor.tis.processing.model.NormalizedContentSegment;
import com.analyzertensor.tis.processing.ocr.OcrDocumentProcessor;
import com.analyzertensor.tis.processing.pdf.PositionalPdfTextExtractor.PageLayout;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Processes digital, scanned, and mixed-mode PDF documents page by page using Apache PDFBox
 * and selective OCR fallback via {@link OcrDocumentProcessor}.
 */
@Component
public class PdfDocumentProcessor implements DocumentProcessor {

    private static final Logger log = LoggerFactory.getLogger(PdfDocumentProcessor.class);

    private final FileStorageService fileStorageService;
    private final PdfTableDetector pdfTableDetector;
    private final OcrDocumentProcessor ocrDocumentProcessor;
    private final ProcessingProperties processingProperties;

    public PdfDocumentProcessor(
            FileStorageService fileStorageService,
            PdfTableDetector pdfTableDetector,
            OcrDocumentProcessor ocrDocumentProcessor,
            ProcessingProperties processingProperties) {
        this.fileStorageService = fileStorageService;
        this.pdfTableDetector = pdfTableDetector;
        this.ocrDocumentProcessor = ocrDocumentProcessor;
        this.processingProperties = processingProperties;
    }

    @Override
    public boolean supports(String fileExtension) {
        return "pdf".equalsIgnoreCase(fileExtension != null ? fileExtension.trim() : "");
    }

    @Override
    public DocumentProcessingResult process(DocumentProcessingRequest request) {
        try (InputStream in = fileStorageService.openStream(request.storageKey());
             RandomAccessReadBuffer readBuffer = new RandomAccessReadBuffer(in);
             PDDocument document = Loader.loadPDF(readBuffer)) {

            if (document.isEncrypted()) {
                return DocumentProcessingResult.failed(
                        request.tenderId(),
                        request.documentId(),
                        document.getNumberOfPages(),
                        "PDF document is encrypted and requires decryption credentials."
                );
            }

            int pageCount = document.getNumberOfPages();
            if (pageCount == 0) {
                return DocumentProcessingResult.failed(
                        request.tenderId(),
                        request.documentId(),
                        0,
                        "PDF document contains zero pages."
                );
            }

            PositionalPdfTextExtractor textExtractor = new PositionalPdfTextExtractor();
            PDFRenderer renderer = new PDFRenderer(document);
            int minDigitalChars = processingProperties.getPdf().getMinDigitalCharsPerPage();
            int ocrDpi = processingProperties.getPdf().getOcrDpi();

            List<NormalizedContentSegment> segments = new ArrayList<>();
            List<Integer> ocrWarningPages = new ArrayList<>();

            for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
                int pageNumber = pageIndex + 1;
                PageLayout layout = textExtractor.extractPage(document, pageNumber);
                PDPage page = document.getPage(pageIndex);
                boolean hasImages = pageContainsImage(page.getResources(), 0);

                boolean digitalExtracted = layout.nonWhitespaceChars() >= minDigitalChars;
                if (digitalExtracted) {
                    segments.addAll(pdfTableDetector.buildPageSegments(request.tenderId(), request.documentId(), layout));
                    continue;
                }

                if (layout.nonWhitespaceChars() > 0) {
                    segments.addAll(pdfTableDetector.buildPageSegments(request.tenderId(), request.documentId(), layout));
                }

                if (hasImages) {
                    BufferedImage rendered = renderer.renderImageWithDPI(pageIndex, ocrDpi, ImageType.GRAY);
                    NormalizedContentSegment ocrSegment = ocrDocumentProcessor.recognizePageImage(
                            request.tenderId(),
                            request.documentId(),
                            pageNumber,
                            request.originalFilename() + "#page=" + pageNumber,
                            rendered,
                            ExtractionMethod.PDF_PAGE_OCR
                    );
                    segments.add(ocrSegment);
                    if (ocrSegment.processingStatus() == SegmentProcessingStatus.OCR_UNAVAILABLE
                            || ocrSegment.processingStatus() == SegmentProcessingStatus.OCR_FAILED) {
                        ocrWarningPages.add(pageNumber);
                    }
                } else if (layout.nonWhitespaceChars() == 0) {
                    Map<String, Object> emptyPayload = new LinkedHashMap<>();
                    emptyPayload.put("page_width", layout.width());
                    emptyPayload.put("page_height", layout.height());
                    segments.add(new NormalizedContentSegment(
                            request.tenderId(),
                            request.documentId(),
                            ContentKind.EMPTY_PAGE,
                            SourceType.PDF_TEXT,
                            "",
                            pageNumber,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            ExtractionMethod.NONE,
                            SegmentProcessingStatus.EMPTY,
                            null,
                            emptyPayload,
                            "Empty page " + pageNumber
                    ));
                }
            }

            if (!ocrWarningPages.isEmpty()) {
                return new DocumentProcessingResult(
                        request.tenderId(),
                        request.documentId(),
                        DocumentProcessingStatus.PARTIAL_SUCCESS,
                        pageCount,
                        segments,
                        "OCR did not complete for scanned page(s): " + ocrWarningPages
                );
            }

            return new DocumentProcessingResult(
                    request.tenderId(),
                    request.documentId(),
                    DocumentProcessingStatus.PROCESSED,
                    pageCount,
                    segments,
                    null
            );
        } catch (InvalidPasswordException ex) {
            log.warn("Encrypted PDF rejected for document {}: {}", request.documentId(), ex.getMessage());
            return DocumentProcessingResult.failed(
                    request.tenderId(),
                    request.documentId(),
                    null,
                    "PDF document is password-protected or encrypted."
            );
        } catch (IOException | RuntimeException ex) {
            log.warn("Failed to process PDF document {}: {}", request.documentId(), ex.getMessage());
            return DocumentProcessingResult.failed(
                    request.tenderId(),
                    request.documentId(),
                    null,
                    "Corrupt or unreadable PDF: " + ex.getMessage()
            );
        }
    }

    private boolean pageContainsImage(PDResources resources, int depth) throws IOException {
        if (resources == null || depth > 3) {
            return false;
        }
        for (COSName name : resources.getXObjectNames()) {
            PDXObject xObject = resources.getXObject(name);
            if (xObject instanceof PDImageXObject) {
                return true;
            }
            if (xObject instanceof PDFormXObject form && pageContainsImage(form.getResources(), depth + 1)) {
                return true;
            }
        }
        return false;
    }
}

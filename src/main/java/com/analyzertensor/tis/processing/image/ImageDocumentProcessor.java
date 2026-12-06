package com.analyzertensor.tis.processing.image;

import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.ingestion.storage.FileStorageService;
import com.analyzertensor.tis.processing.DocumentProcessor;
import com.analyzertensor.tis.processing.model.DocumentProcessingRequest;
import com.analyzertensor.tis.processing.model.DocumentProcessingResult;
import com.analyzertensor.tis.processing.model.NormalizedContentSegment;
import com.analyzertensor.tis.processing.ocr.OcrDocumentProcessor;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Processes standalone PNG and JPG/JPEG image documents via {@link OcrDocumentProcessor}.
 */
@Component
public class ImageDocumentProcessor implements DocumentProcessor {

    private static final Logger log = LoggerFactory.getLogger(ImageDocumentProcessor.class);
    private static final Set<String> SUPPORTED_EXTENSIONS = Set.of("png", "jpg", "jpeg");

    private final FileStorageService fileStorageService;
    private final OcrDocumentProcessor ocrDocumentProcessor;

    public ImageDocumentProcessor(
            FileStorageService fileStorageService,
            OcrDocumentProcessor ocrDocumentProcessor) {
        this.fileStorageService = fileStorageService;
        this.ocrDocumentProcessor = ocrDocumentProcessor;
    }

    @Override
    public boolean supports(String fileExtension) {
        return fileExtension != null && SUPPORTED_EXTENSIONS.contains(fileExtension.toLowerCase(Locale.ROOT));
    }

    @Override
    public DocumentProcessingResult process(DocumentProcessingRequest request) {
        BufferedImage image;
        try (InputStream in = fileStorageService.openStream(request.storageKey())) {
            image = ImageIO.read(in);
        } catch (IOException | RuntimeException ex) {
            log.warn("Failed to read image document {}: {}", request.documentId(), ex.getMessage());
            return DocumentProcessingResult.failed(
                    request.tenderId(),
                    request.documentId(),
                    null,
                    "Failed to read image document: " + ex.getMessage()
            );
        }

        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return DocumentProcessingResult.failed(
                    request.tenderId(),
                    request.documentId(),
                    null,
                    "Image document is corrupt or could not be decoded."
            );
        }

        NormalizedContentSegment segment = ocrDocumentProcessor.recognizePageImage(
                request.tenderId(),
                request.documentId(),
                1,
                request.originalFilename(),
                image,
                ExtractionMethod.IMAGE_OCR
        );

        DocumentProcessingStatus status = switch (segment.processingStatus()) {
            case EXTRACTED, EMPTY -> DocumentProcessingStatus.PROCESSED;
            case OCR_UNAVAILABLE, OCR_FAILED -> DocumentProcessingStatus.PARTIAL_SUCCESS;
            case FAILED -> DocumentProcessingStatus.FAILED;
        };

        String errorSummary = null;
        if (segment.processingStatus() == SegmentProcessingStatus.OCR_UNAVAILABLE
                || segment.processingStatus() == SegmentProcessingStatus.OCR_FAILED) {
            Object errObj = segment.structuredPayload().get("ocr_error");
            errorSummary = errObj != null ? errObj.toString() : "OCR did not complete.";
        }

        return new DocumentProcessingResult(
                request.tenderId(),
                request.documentId(),
                status,
                1,
                List.of(segment),
                errorSummary
        );
    }
}

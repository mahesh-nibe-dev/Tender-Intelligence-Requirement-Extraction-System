package com.analyzertensor.tis.processing.ocr;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.processing.model.NormalizedContentSegment;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Coordinates OCR execution for scanned PDF pages and standalone image documents.
 */
@Service
public class OcrDocumentProcessor {

    private final OcrEngine ocrEngine;

    public OcrDocumentProcessor(OcrEngine ocrEngine) {
        this.ocrEngine = ocrEngine;
    }

    public NormalizedContentSegment recognizePageImage(
            UUID tenderId,
            UUID documentId,
            Integer pageNumber,
            String sourceLabel,
            BufferedImage image,
            ExtractionMethod extractionMethod) {
        OcrRecognitionResult ocrResult = ocrEngine.recognize(
                image,
                new OcrContext(documentId, pageNumber, sourceLabel)
        );

        SegmentProcessingStatus segmentStatus = switch (ocrResult.status()) {
            case SUCCESS -> SegmentProcessingStatus.EXTRACTED;
            case EMPTY -> SegmentProcessingStatus.EMPTY;
            case UNAVAILABLE -> SegmentProcessingStatus.OCR_UNAVAILABLE;
            case FAILED -> SegmentProcessingStatus.OCR_FAILED;
        };

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("image_width", image != null ? image.getWidth() : null);
        payload.put("image_height", image != null ? image.getHeight() : null);
        payload.put("ocr_status", ocrResult.status().name());
        if (ocrResult.errorMessage() != null) {
            payload.put("ocr_error", ocrResult.errorMessage());
        }

        String text = ocrResult.text() != null ? ocrResult.text() : "";
        String excerpt = buildExcerpt(text, ocrResult.status(), ocrResult.errorMessage(), pageNumber);

        return new NormalizedContentSegment(
                tenderId,
                documentId,
                ContentKind.OCR_BLOCK,
                SourceType.OCR_BLOCK,
                text,
                pageNumber,
                null,
                null,
                null,
                null,
                null,
                null,
                extractionMethod,
                segmentStatus,
                ocrResult.confidence(),
                payload,
                excerpt
        );
    }

    private String buildExcerpt(
            String text,
            OcrRecognitionResult.Status status,
            String errorMessage,
            Integer pageNumber) {
        if (!text.isBlank()) {
            return text.length() > 300 ? text.substring(0, 300) : text;
        }
        String pageLabel = pageNumber != null ? "page " + pageNumber : "image";
        return switch (status) {
            case UNAVAILABLE -> "OCR unavailable for " + pageLabel + ": " + errorMessage;
            case FAILED -> "OCR failed for " + pageLabel + ": " + errorMessage;
            case EMPTY, SUCCESS -> "No text detected by OCR on " + pageLabel;
        };
    }
}

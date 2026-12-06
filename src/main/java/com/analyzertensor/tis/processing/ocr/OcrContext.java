package com.analyzertensor.tis.processing.ocr;

import java.util.UUID;

/**
 * Contextual coordinates passed into an OCR recognition invocation.
 */
public record OcrContext(
        UUID documentId,
        Integer pageNumber,
        String sourceLabel
) {
}

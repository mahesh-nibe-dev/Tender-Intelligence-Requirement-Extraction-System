package com.analyzertensor.tis.processing.ocr;

import java.math.BigDecimal;

/**
 * Outcome of an OCR recognition attempt, preserving confidence or failure details without fabricating text.
 */
public record OcrRecognitionResult(
        Status status,
        String text,
        BigDecimal confidence,
        String errorMessage
) {

    public enum Status {
        SUCCESS,
        EMPTY,
        UNAVAILABLE,
        FAILED
    }

    public static OcrRecognitionResult success(String text, BigDecimal confidence) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty()) {
            return new OcrRecognitionResult(Status.EMPTY, "", confidence, null);
        }
        return new OcrRecognitionResult(Status.SUCCESS, trimmed, confidence, null);
    }

    public static OcrRecognitionResult unavailable(String reason) {
        return new OcrRecognitionResult(Status.UNAVAILABLE, "", null, reason);
    }

    public static OcrRecognitionResult failed(String reason) {
        return new OcrRecognitionResult(Status.FAILED, "", null, reason);
    }
}

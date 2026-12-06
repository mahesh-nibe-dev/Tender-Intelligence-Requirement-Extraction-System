package com.analyzertensor.tis.common.enums;

/**
 * Outcome status of an individual extracted content segment or page.
 */
public enum SegmentProcessingStatus {
    EXTRACTED,
    EMPTY,
    OCR_UNAVAILABLE,
    OCR_FAILED,
    FAILED
}

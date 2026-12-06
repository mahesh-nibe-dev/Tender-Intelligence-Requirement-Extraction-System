package com.analyzertensor.tis.common.enums;

/**
 * Document-level extraction processing status (distinct from upload ingestion status).
 */
public enum DocumentProcessingStatus {
    PENDING,
    PROCESSING,
    PROCESSED,
    PARTIAL_SUCCESS,
    FAILED
}

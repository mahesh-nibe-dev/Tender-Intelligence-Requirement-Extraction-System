package com.analyzertensor.tis.common.enums;

/**
 * Per-document ingestion and processing status.
 */
public enum IngestionStatus {
    INGESTED,
    DUPLICATE_SKIPPED,
    UNSUPPORTED,
    FAILED,
    PROCESSED
}

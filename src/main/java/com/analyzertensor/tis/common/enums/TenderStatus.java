package com.analyzertensor.tis.common.enums;

/**
 * Lifecycle status of a tender processing workspace.
 */
public enum TenderStatus {
    CREATED,
    INGESTED,
    PROCESSING,
    COMPLETED,
    COMPLETED_WITH_WARNINGS,
    FAILED
}

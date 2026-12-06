package com.analyzertensor.tis.common.exception;

/**
 * Thrown when a batch-level ingestion request violates structural or limit constraints.
 */
public class IngestionValidationException extends RuntimeException {

    public IngestionValidationException(String message) {
        super(message);
    }
}

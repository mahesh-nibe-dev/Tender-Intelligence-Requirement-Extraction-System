package com.analyzertensor.tis.common.exception;

/**
 * Thrown when rendering or serializing a tender intelligence report export fails.
 */
public class ReportExportException extends RuntimeException {

    public ReportExportException(String message, Throwable cause) {
        super(message, cause);
    }
}

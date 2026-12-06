package com.analyzertensor.tis.common.exception;

/**
 * Thrown when a caller requests a tender intelligence report export in an unsupported format.
 */
public class UnsupportedExportFormatException extends RuntimeException {

    public UnsupportedExportFormatException(String requestedFormat) {
        super("Unsupported export format '" + requestedFormat + "'. Supported formats: json, pdf.");
    }
}

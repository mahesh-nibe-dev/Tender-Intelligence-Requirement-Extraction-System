package com.analyzertensor.tis.common.exception;

/**
 * Thrown when storing, reading, or deleting a document artifact fails.
 */
public class StorageException extends RuntimeException {

    public StorageException(String message) {
        super(message);
    }

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}

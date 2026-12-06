package com.analyzertensor.tis.common.exception;

import java.util.UUID;

/**
 * Thrown when a requested tender document does not exist within a tender workspace.
 */
public class DocumentNotFoundException extends RuntimeException {

    public DocumentNotFoundException(UUID tenderId, UUID documentId) {
        super("Document " + documentId + " was not found for tender " + tenderId + ".");
    }
}

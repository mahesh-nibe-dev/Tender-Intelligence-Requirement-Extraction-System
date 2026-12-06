package com.analyzertensor.tis.common.exception;

import java.util.UUID;

/**
 * Thrown when a requested tender workspace does not exist.
 */
public class TenderNotFoundException extends RuntimeException {

    public TenderNotFoundException(UUID tenderId) {
        super("Tender with id " + tenderId + " was not found.");
    }
}

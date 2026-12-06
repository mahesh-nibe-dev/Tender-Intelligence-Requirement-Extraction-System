package com.analyzertensor.tis.processing.model;

import java.util.UUID;

/**
 * Input descriptor passed to format-specific {@link com.analyzertensor.tis.processing.DocumentProcessor}
 * implementations.
 */
public record DocumentProcessingRequest(
        UUID tenderId,
        UUID documentId,
        String originalFilename,
        String fileExtension,
        String storageKey
) {
}

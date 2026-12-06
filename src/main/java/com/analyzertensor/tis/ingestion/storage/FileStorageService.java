package com.analyzertensor.tis.ingestion.storage;

import java.io.InputStream;
import java.util.UUID;

/**
 * Storage abstraction for persisting raw tender documents outside database binary columns.
 */
public interface FileStorageService {

    /**
     * Persists document bytes using a server-controlled storage key.
     *
     * @return internal storage key (never exposed via public APIs)
     */
    String store(UUID tenderId, UUID documentId, String extension, byte[] content);

    /**
     * Opens a stream to read a stored document artifact.
     */
    InputStream openStream(String storageKey);

    /**
     * Deletes a stored artifact if present (used for rollback/cleanup on failures).
     */
    void deleteIfExists(String storageKey);

    /**
     * Checks whether an artifact exists for the given storage key.
     */
    boolean exists(String storageKey);
}

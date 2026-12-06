package com.analyzertensor.tis.ingestion.storage;

import com.analyzertensor.tis.common.exception.StorageException;
import com.analyzertensor.tis.ingestion.config.StorageProperties;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Local filesystem implementation of {@link FileStorageService} with path-traversal protection
 * and server-controlled UUID filenames.
 */
@Service
public class LocalFileStorageService implements FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(LocalFileStorageService.class);
    private static final Pattern SAFE_EXTENSION = Pattern.compile("^[a-z0-9]{1,10}$");

    private final Path rootPath;

    public LocalFileStorageService(StorageProperties properties) {
        this.rootPath = Path.of(properties.getBasePath()).toAbsolutePath().normalize();
    }

    @Override
    public String store(UUID tenderId, UUID documentId, String extension, byte[] content) {
        Objects.requireNonNull(tenderId, "tenderId must not be null");
        Objects.requireNonNull(documentId, "documentId must not be null");
        Objects.requireNonNull(content, "content must not be null");

        if (extension == null || !SAFE_EXTENSION.matcher(extension).matches()) {
            throw new StorageException("Invalid storage extension: " + extension);
        }

        String storageKey = tenderId + "/" + documentId + "." + extension;
        Path targetPath = resolveSafePath(storageKey);
        Path tempFile = null;

        try {
            Files.createDirectories(targetPath.getParent());
            tempFile = Files.createTempFile(targetPath.getParent(), documentId.toString(), ".tmp");
            Files.write(tempFile, content);
            Files.move(tempFile, targetPath, StandardCopyOption.REPLACE_EXISTING);
            return storageKey;
        } catch (IOException ex) {
            cleanupQuietly(tempFile);
            throw new StorageException("Failed to store document artifact for tender " + tenderId, ex);
        }
    }

    @Override
    public InputStream openStream(String storageKey) {
        Path targetPath = resolveSafePath(storageKey);
        try {
            return Files.newInputStream(targetPath);
        } catch (IOException ex) {
            throw new StorageException("Failed to read stored document artifact", ex);
        }
    }

    @Override
    public void deleteIfExists(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }
        try {
            Path targetPath = resolveSafePath(storageKey);
            Files.deleteIfExists(targetPath);
        } catch (IOException ex) {
            log.warn("Failed to clean up stored artifact {}: {}", storageKey, ex.getMessage());
        }
    }

    @Override
    public boolean exists(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return false;
        }
        Path targetPath = resolveSafePath(storageKey);
        return Files.exists(targetPath);
    }

    private Path resolveSafePath(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            throw new StorageException("Storage key must not be blank");
        }
        Path resolved = rootPath.resolve(storageKey).normalize();
        if (!resolved.startsWith(rootPath)) {
            throw new StorageException("Rejected storage path outside configured root");
        }
        return resolved;
    }

    private void cleanupQuietly(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ex) {
                log.warn("Failed to delete temporary upload file {}: {}", path, ex.getMessage());
            }
        }
    }
}

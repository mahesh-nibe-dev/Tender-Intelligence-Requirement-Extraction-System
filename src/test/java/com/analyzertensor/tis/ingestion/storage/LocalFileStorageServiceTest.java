package com.analyzertensor.tis.ingestion.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.analyzertensor.tis.common.exception.StorageException;
import com.analyzertensor.tis.ingestion.config.StorageProperties;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalFileStorageServiceTest {

    @TempDir
    Path tempDir;

    private LocalFileStorageService storageService;

    @BeforeEach
    void setUp() {
        StorageProperties props = new StorageProperties();
        props.setBasePath(tempDir.toString());
        storageService = new LocalFileStorageService(props);
    }

    @Test
    void storesReadsAndDeletesUsingServerControlledKey() throws Exception {
        UUID tenderId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        byte[] payload = "tender-bytes".getBytes(StandardCharsets.UTF_8);

        String key = storageService.store(tenderId, documentId, "pdf", payload);

        assertThat(key).isEqualTo(tenderId + "/" + documentId + ".pdf");
        assertThat(storageService.exists(key)).isTrue();

        try (InputStream in = storageService.openStream(key)) {
            assertThat(in.readAllBytes()).isEqualTo(payload);
        }

        storageService.deleteIfExists(key);
        assertThat(storageService.exists(key)).isFalse();
    }

    @Test
    void rejectsUnsafeExtensionAndPathTraversalKeys() {
        UUID tenderId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();

        assertThatThrownBy(() -> storageService.store(tenderId, documentId, "../pdf", new byte[]{1}))
                .isInstanceOf(StorageException.class);

        assertThatThrownBy(() -> storageService.openStream("../../etc/passwd"))
                .isInstanceOf(StorageException.class);
    }
}

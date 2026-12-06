package com.analyzertensor.tis.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.exception.StorageException;
import com.analyzertensor.tis.ingestion.TestFileFixtures;
import com.analyzertensor.tis.ingestion.service.DocumentIngestionService.IngestionBatchResult;
import com.analyzertensor.tis.ingestion.storage.FileStorageService;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.tender.TenderService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Verifies fault isolation when storage fails and automatic file cleanup when DB persistence fails.
 */
@SpringBootTest
@ActiveProfiles("test")
class StorageFailureAndCleanupTest {

    @TempDir
    static Path tempStorageDir;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("tis.storage.local.base-path", () -> tempStorageDir.toString());
    }

    @Autowired
    private TenderService tenderService;

    @Autowired
    private DocumentIngestionService documentIngestionService;

    @Autowired
    private TenderRepository tenderRepository;

    @Autowired
    private TenderDocumentRepository tenderDocumentRepository;

    @MockitoSpyBean
    private FileStorageService fileStorageService;

    @MockitoSpyBean
    private DocumentPersistenceService documentPersistenceService;

    @BeforeEach
    void cleanUp() throws IOException {
        tenderDocumentRepository.deleteAll();
        tenderRepository.deleteAll();
        try (Stream<Path> paths = Files.walk(tempStorageDir)) {
            paths.filter(p -> !p.equals(tempStorageDir))
                    .sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                        }
                    });
        }
    }

    @Test
    void storageFailureForOneFileDoesNotAbortValidSibling() throws IOException {
        TenderEntity tender = tenderService.createTender("Storage Failure Isolation", null, null);

        doThrow(new StorageException("Simulated disk error"))
                .when(fileStorageService)
                .store(eq(tender.getId()), any(), eq("png"), any());

        MockMultipartFile pdf = new MockMultipartFile(
                "files", "ok.pdf", "application/pdf", TestFileFixtures.validPdf("OK"));
        MockMultipartFile png = new MockMultipartFile(
                "files", "fail_storage.png", "image/png", TestFileFixtures.validPng(0x223344));

        IngestionBatchResult result = documentIngestionService.ingestFiles(tender.getId(), List.of(pdf, png));

        assertThat(result.acceptedCount()).isEqualTo(1);
        assertThat(result.failedCount()).isEqualTo(1);
        assertThat(result.documents().get(0).ingestionStatus()).isEqualTo(IngestionStatus.INGESTED);
        assertThat(result.documents().get(1).ingestionStatus()).isEqualTo(IngestionStatus.FAILED);
        assertThat(countFilesInStorage()).isEqualTo(1);
    }

    @Test
    void cleansUpStoredFileWhenMetadataPersistenceFails() throws IOException {
        TenderEntity tender = tenderService.createTender("DB Cleanup Verification", null, null);

        doThrow(new RuntimeException("Simulated DB write failure"))
                .when(documentPersistenceService)
                .saveIngestedDocument(eq(tender.getId()), any(), any(), any(), any(), any(Long.class), any(), any());

        MockMultipartFile pdf = new MockMultipartFile(
                "files", "orphan_check.pdf", "application/pdf", TestFileFixtures.validPdf("Orphan Check"));

        IngestionBatchResult result = documentIngestionService.ingestFiles(tender.getId(), List.of(pdf));

        assertThat(result.acceptedCount()).isZero();
        assertThat(result.failedCount()).isEqualTo(1);
        assertThat(result.documents().get(0).ingestionStatus()).isEqualTo(IngestionStatus.FAILED);
        assertThat(countFilesInStorage()).isZero();
        assertThat(tenderDocumentRepository.findByTenderIdOrderByUploadedAtAsc(tender.getId())).isEmpty();
    }

    private long countFilesInStorage() throws IOException {
        try (Stream<Path> walk = Files.walk(tempStorageDir)) {
            return walk.filter(Files::isRegularFile).count();
        }
    }
}

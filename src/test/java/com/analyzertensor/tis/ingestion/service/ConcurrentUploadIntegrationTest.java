package com.analyzertensor.tis.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.ingestion.TestFileFixtures;
import com.analyzertensor.tis.ingestion.service.DocumentIngestionService.IngestionBatchResult;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.tender.TenderService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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

/**
 * Verifies thread-safety and database uniqueness enforcement under concurrent uploads.
 */
@SpringBootTest
@ActiveProfiles("test")
class ConcurrentUploadIntegrationTest {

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
    void concurrentDistinctUploadsAllSucceed() throws Exception {
        TenderEntity tender = tenderService.createTender("Concurrent Distinct", null, null);
        int threads = 6;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threads);

        try {
            List<Callable<IngestionBatchResult>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                tasks.add(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    MockMultipartFile file = new MockMultipartFile(
                            "files",
                            "doc_" + idx + ".pdf",
                            "application/pdf",
                            TestFileFixtures.validPdf("Unique Content " + idx)
                    );
                    return documentIngestionService.ingestFiles(tender.getId(), List.of(file));
                });
            }

            List<Future<IngestionBatchResult>> futures = new ArrayList<>();
            for (Callable<IngestionBatchResult> task : tasks) {
                futures.add(executor.submit(task));
            }
            ready.await(5, TimeUnit.SECONDS);
            start.countDown();

            int totalAccepted = 0;
            for (Future<IngestionBatchResult> future : futures) {
                IngestionBatchResult res = future.get(15, TimeUnit.SECONDS);
                totalAccepted += res.acceptedCount();
            }

            assertThat(totalAccepted).isEqualTo(threads);
            assertThat(tenderDocumentRepository.countByTenderIdAndIngestionStatus(
                    tender.getId(), IngestionStatus.INGESTED)).isEqualTo(threads);
            assertThat(countFilesInStorage()).isEqualTo(threads);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentDuplicateUploadsStoreExactlyOnePhysicalFileAndOneIngestedRecord() throws Exception {
        TenderEntity tender = tenderService.createTender("Concurrent Duplicate Race", null, null);
        byte[] sharedPdf = TestFileFixtures.validPdf("Identical Tender Document");
        int threads = 6;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threads);

        try {
            List<Callable<IngestionBatchResult>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                tasks.add(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    MockMultipartFile file = new MockMultipartFile(
                            "files",
                            "same_" + idx + ".pdf",
                            "application/pdf",
                            sharedPdf
                    );
                    return documentIngestionService.ingestFiles(tender.getId(), List.of(file));
                });
            }

            List<Future<IngestionBatchResult>> futures = new ArrayList<>();
            for (Callable<IngestionBatchResult> task : tasks) {
                futures.add(executor.submit(task));
            }
            ready.await(5, TimeUnit.SECONDS);
            start.countDown();

            int totalAccepted = 0;
            int totalDuplicates = 0;
            int totalFailed = 0;
            for (Future<IngestionBatchResult> future : futures) {
                IngestionBatchResult res = future.get(15, TimeUnit.SECONDS);
                totalAccepted += res.acceptedCount();
                totalDuplicates += res.duplicateCount();
                totalFailed += res.failedCount();
            }

            assertThat(totalAccepted).isEqualTo(1);
            assertThat(totalDuplicates).isEqualTo(threads - 1);
            assertThat(totalFailed).isZero();
            assertThat(tenderDocumentRepository.countByTenderIdAndIngestionStatus(
                    tender.getId(), IngestionStatus.INGESTED)).isEqualTo(1);
            assertThat(countFilesInStorage()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    private long countFilesInStorage() throws IOException {
        try (Stream<Path> walk = Files.walk(tempStorageDir)) {
            return walk.filter(Files::isRegularFile).count();
        }
    }
}

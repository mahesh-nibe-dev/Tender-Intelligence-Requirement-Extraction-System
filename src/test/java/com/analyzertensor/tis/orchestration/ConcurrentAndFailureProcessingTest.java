package com.analyzertensor.tis.orchestration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.ingestion.TestFileFixtures;
import com.analyzertensor.tis.ingestion.service.DocumentIngestionService;
import com.analyzertensor.tis.ingestion.service.DocumentIngestionService.IngestionBatchResult;
import com.analyzertensor.tis.orchestration.TenderProcessingOrchestrator.DocumentProcessingSummaryItem;
import com.analyzertensor.tis.orchestration.TenderProcessingOrchestrator.ProcessingOutcome;
import com.analyzertensor.tis.orchestration.TenderProcessingOrchestrator.TenderProcessingSummary;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.persistence.repository.ExtractedContentRepository;
import com.analyzertensor.tis.persistence.repository.SourceReferenceRepository;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.tender.TenderService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Verifies persistence failure isolation and concurrent processing claim locking.
 */
@SpringBootTest
@ActiveProfiles("test")
class ConcurrentAndFailureProcessingTest {

    @TempDir
    static Path tempStorageDir;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("tis.storage.local.base-path", () -> tempStorageDir.toString());
    }

    @Autowired
    private TenderService tenderService;

    @Autowired
    private DocumentIngestionService ingestionService;

    @Autowired
    private TenderProcessingOrchestrator orchestrator;

    @Autowired
    private TenderRepository tenderRepository;

    @Autowired
    private TenderDocumentRepository tenderDocumentRepository;

    @Autowired
    private ExtractedContentRepository extractedContentRepository;

    @Autowired
    private SourceReferenceRepository sourceReferenceRepository;

    @MockitoSpyBean
    private DocumentProcessingPersistenceService persistenceService;

    @BeforeEach
    void cleanUp() throws IOException {
        extractedContentRepository.deleteAll();
        sourceReferenceRepository.deleteAll();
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
    void isolatesPersistenceFailureWithoutBreakingSiblingDocumentProcessing() {
        TenderEntity tender = tenderService.createTender("Persistence Failure Isolation", null, null);
        MockMultipartFile doc1 = new MockMultipartFile(
                "files", "doc1.pdf", "application/pdf", TestFileFixtures.validPdf("Doc One"));
        MockMultipartFile doc2 = new MockMultipartFile(
                "files", "doc2.pdf", "application/pdf", TestFileFixtures.validPdf("Doc Two"));

        IngestionBatchResult batch = ingestionService.ingestFiles(tender.getId(), List.of(doc1, doc2));
        UUID failingDocId = batch.documents().get(0).documentId();
        UUID succeedingDocId = batch.documents().get(1).documentId();

        doThrow(new RuntimeException("Simulated DB write failure"))
                .when(persistenceService)
                .persistProcessingOutcome(eq(tender.getId()), eq(failingDocId), any(), any(), any(), any());

        TenderProcessingSummary summary = orchestrator.processTender(tender.getId());

        assertThat(summary.status()).isEqualTo(TenderStatus.COMPLETED_WITH_WARNINGS);
        assertThat(summary.failedDocuments()).isEqualTo(1);
        assertThat(summary.processedDocuments()).isEqualTo(1);

        TenderDocumentEntity failedDoc = tenderDocumentRepository.findById(failingDocId).orElseThrow();
        assertThat(failedDoc.getProcessingStatus()).isEqualTo(DocumentProcessingStatus.FAILED);
        assertThat(failedDoc.getProcessingError()).contains("Simulated DB write failure");

        TenderDocumentEntity okDoc = tenderDocumentRepository.findById(succeedingDocId).orElseThrow();
        assertThat(okDoc.getProcessingStatus()).isEqualTo(DocumentProcessingStatus.PROCESSED);
        assertThat(extractedContentRepository.findByDocumentIdWithSourceOrderBySequenceOrderAsc(succeedingDocId))
                .isNotEmpty();
    }

    @Test
    void concurrentDocumentProcessingClaimsExactlyOnceWithoutDuplicateSegments() throws Exception {
        TenderEntity tender = tenderService.createTender("Concurrent Processing", null, null);
        MockMultipartFile pdf = new MockMultipartFile(
                "files", "concurrent.pdf", "application/pdf", TestFileFixtures.multiPageDigitalPdfWithTable());

        IngestionBatchResult batch = ingestionService.ingestFiles(tender.getId(), List.of(pdf));
        UUID documentId = batch.documents().get(0).documentId();

        int threads = 5;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threads);

        try {
            List<Callable<DocumentProcessingSummaryItem>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                tasks.add(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return orchestrator.processDocument(tender.getId(), documentId);
                });
            }
            List<Future<DocumentProcessingSummaryItem>> futures = new ArrayList<>();
            for (Callable<DocumentProcessingSummaryItem> task : tasks) {
                futures.add(executor.submit(task));
            }
            ready.await(5, TimeUnit.SECONDS);
            start.countDown();

            int processedRuns = 0;
            int skippedRuns = 0;
            int expectedSegmentCount = 0;
            for (Future<DocumentProcessingSummaryItem> future : futures) {
                DocumentProcessingSummaryItem item = future.get(15, TimeUnit.SECONDS);
                if (item.outcome() == ProcessingOutcome.PROCESSED) {
                    processedRuns++;
                    expectedSegmentCount = item.segmentsExtracted();
                } else if (item.outcome() == ProcessingOutcome.SKIPPED) {
                    skippedRuns++;
                }
            }

            assertThat(processedRuns).isEqualTo(1);
            assertThat(skippedRuns).isEqualTo(threads - 1);
            assertThat(expectedSegmentCount).isGreaterThan(0);
            assertThat(extractedContentRepository.findByDocumentIdWithSourceOrderBySequenceOrderAsc(documentId))
                    .hasSize(expectedSegmentCount);
        } finally {
            executor.shutdownNow();
        }
    }
}

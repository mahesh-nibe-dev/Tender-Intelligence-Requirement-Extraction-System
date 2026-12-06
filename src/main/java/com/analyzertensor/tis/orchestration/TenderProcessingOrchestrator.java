package com.analyzertensor.tis.orchestration;

import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.exception.DocumentNotFoundException;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.normalization.DocumentNormalizationService;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.repository.ExtractedContentRepository;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.processing.DocumentProcessingRouter;
import com.analyzertensor.tis.processing.DocumentProcessor;
import com.analyzertensor.tis.processing.model.DocumentProcessingRequest;
import com.analyzertensor.tis.processing.model.DocumentProcessingResult;
import com.analyzertensor.tis.processing.model.NormalizedContentSegment;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Coordinates document-level extraction across ingested tender files while enforcing
 * duplicate-processing prevention, partial-failure resilience, and persistence isolation.
 */
@Service
public class TenderProcessingOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(TenderProcessingOrchestrator.class);

    private final TenderRepository tenderRepository;
    private final TenderDocumentRepository tenderDocumentRepository;
    private final ExtractedContentRepository extractedContentRepository;
    private final DocumentProcessingRouter processingRouter;
    private final DocumentNormalizationService normalizationService;
    private final DocumentProcessingPersistenceService persistenceService;

    public TenderProcessingOrchestrator(
            TenderRepository tenderRepository,
            TenderDocumentRepository tenderDocumentRepository,
            ExtractedContentRepository extractedContentRepository,
            DocumentProcessingRouter processingRouter,
            DocumentNormalizationService normalizationService,
            DocumentProcessingPersistenceService persistenceService) {
        this.tenderRepository = tenderRepository;
        this.tenderDocumentRepository = tenderDocumentRepository;
        this.extractedContentRepository = extractedContentRepository;
        this.processingRouter = processingRouter;
        this.normalizationService = normalizationService;
        this.persistenceService = persistenceService;
    }

    public TenderProcessingSummary processTender(UUID tenderId) {
        if (!tenderRepository.existsById(tenderId)) {
            throw new TenderNotFoundException(tenderId);
        }

        Instant start = Instant.now();
        persistenceService.updateTenderProcessingState(
                tenderId,
                TenderStatus.PROCESSING,
                "DOCUMENT_PROCESSING",
                null,
                start,
                null
        );

        List<TenderDocumentEntity> documents = tenderDocumentRepository.findByTenderIdOrderByUploadedAtAsc(tenderId);
        List<DocumentProcessingSummaryItem> itemResults = new ArrayList<>();

        int processedCount = 0;
        int partialCount = 0;
        int failedCount = 0;
        int skippedCount = 0;
        int totalSegments = 0;

        for (TenderDocumentEntity doc : documents) {
            DocumentProcessingSummaryItem item = processSingleDocumentInternal(doc);
            itemResults.add(item);
            totalSegments += item.segmentsExtracted();
            switch (item.outcome()) {
                case PROCESSED -> processedCount++;
                case PARTIAL_SUCCESS -> partialCount++;
                case FAILED -> failedCount++;
                case SKIPPED -> skippedCount++;
            }
        }

        TenderStatus finalTenderStatus;
        String finalError = null;
        if (failedCount > 0 && processedCount == 0 && partialCount == 0) {
            finalTenderStatus = TenderStatus.FAILED;
            finalError = "All eligible documents failed processing.";
        } else if (failedCount > 0 || partialCount > 0) {
            finalTenderStatus = TenderStatus.COMPLETED_WITH_WARNINGS;
            finalError = "One or more documents completed with warnings or failures.";
        } else {
            finalTenderStatus = TenderStatus.COMPLETED;
        }

        Instant completedAt = Instant.now();
        persistenceService.updateTenderProcessingState(
                tenderId,
                finalTenderStatus,
                "DOCUMENT_PROCESSING_COMPLETE",
                finalError,
                completedAt,
                completedAt
        );

        return new TenderProcessingSummary(
                tenderId,
                finalTenderStatus,
                processedCount,
                partialCount,
                failedCount,
                skippedCount,
                totalSegments,
                itemResults
        );
    }

    public DocumentProcessingSummaryItem processDocument(UUID tenderId, UUID documentId) {
        if (!tenderRepository.existsById(tenderId)) {
            throw new TenderNotFoundException(tenderId);
        }
        TenderDocumentEntity doc = tenderDocumentRepository.findById(documentId)
                .filter(d -> d.getTender().getId().equals(tenderId))
                .orElseThrow(() -> new DocumentNotFoundException(tenderId, documentId));
        return processSingleDocumentInternal(doc);
    }

    @Transactional(readOnly = true)
    public List<ExtractedContentEntity> getDocumentContents(UUID tenderId, UUID documentId) {
        if (!tenderRepository.existsById(tenderId)) {
            throw new TenderNotFoundException(tenderId);
        }
        TenderDocumentEntity doc = tenderDocumentRepository.findById(documentId)
                .filter(d -> d.getTender().getId().equals(tenderId))
                .orElseThrow(() -> new DocumentNotFoundException(tenderId, documentId));
        return extractedContentRepository.findByDocumentIdWithSourceOrderBySequenceOrderAsc(doc.getId());
    }

    private DocumentProcessingSummaryItem processSingleDocumentInternal(TenderDocumentEntity doc) {
        if (doc.getIngestionStatus() != IngestionStatus.INGESTED) {
            return new DocumentProcessingSummaryItem(
                    doc.getId(),
                    doc.getOriginalFilename(),
                    ProcessingOutcome.SKIPPED,
                    0,
                    "Skipped document with ingestion status " + doc.getIngestionStatus()
            );
        }

        boolean claimed = persistenceService.claimDocumentForProcessing(doc.getId());
        if (!claimed) {
            log.debug("Document {} already claimed or processed; skipping duplicate execution", doc.getId());
            return new DocumentProcessingSummaryItem(
                    doc.getId(),
                    doc.getOriginalFilename(),
                    ProcessingOutcome.SKIPPED,
                    0,
                    "Document is already processing or processed."
            );
        }

        Optional<DocumentProcessor> processorOpt = processingRouter.findProcessor(doc.getFileExtension());
        if (processorOpt.isEmpty()) {
            String message = "No document processor registered for extension: " + doc.getFileExtension();
            persistenceService.markDocumentFailedSafely(doc.getId(), message);
            return new DocumentProcessingSummaryItem(
                    doc.getId(),
                    doc.getOriginalFilename(),
                    ProcessingOutcome.FAILED,
                    0,
                    message
            );
        }

        DocumentProcessingResult rawResult;
        try {
            rawResult = processorOpt.get().process(new DocumentProcessingRequest(
                    doc.getTender().getId(),
                    doc.getId(),
                    doc.getOriginalFilename(),
                    doc.getFileExtension(),
                    doc.getStorageKey()
            ));
        } catch (RuntimeException ex) {
            String message = "Unexpected processor error: " + ex.getMessage();
            log.error("Processor failed for document {}: {}", doc.getId(), ex.getMessage(), ex);
            persistenceService.markDocumentFailedSafely(doc.getId(), message);
            return new DocumentProcessingSummaryItem(
                    doc.getId(),
                    doc.getOriginalFilename(),
                    ProcessingOutcome.FAILED,
                    0,
                    message
            );
        }

        List<NormalizedContentSegment> normalized = normalizationService.normalize(rawResult.segments());

        try {
            int savedSegments = persistenceService.persistProcessingOutcome(
                    doc.getTender().getId(),
                    doc.getId(),
                    rawResult.status(),
                    rawResult.pageCount(),
                    normalized,
                    rawResult.errorSummary()
            );

            ProcessingOutcome outcome = switch (rawResult.status()) {
                case PROCESSED -> ProcessingOutcome.PROCESSED;
                case PARTIAL_SUCCESS -> ProcessingOutcome.PARTIAL_SUCCESS;
                case FAILED, PENDING, PROCESSING -> ProcessingOutcome.FAILED;
            };

            return new DocumentProcessingSummaryItem(
                    doc.getId(),
                    doc.getOriginalFilename(),
                    outcome,
                    savedSegments,
                    rawResult.errorSummary() != null ? rawResult.errorSummary() : "Processed"
            );
        } catch (RuntimeException ex) {
            String message = "Failed to persist extracted content: " + ex.getMessage();
            log.error("Persistence error while processing document {}: {}", doc.getId(), ex.getMessage(), ex);
            try {
                persistenceService.markDocumentFailedSafely(doc.getId(), message);
            } catch (RuntimeException markEx) {
                log.error("Could not mark document {} as FAILED: {}", doc.getId(), markEx.getMessage());
            }
            return new DocumentProcessingSummaryItem(
                    doc.getId(),
                    doc.getOriginalFilename(),
                    ProcessingOutcome.FAILED,
                    0,
                    message
            );
        }
    }

    public enum ProcessingOutcome {
        PROCESSED,
        PARTIAL_SUCCESS,
        FAILED,
        SKIPPED
    }

    public record DocumentProcessingSummaryItem(
            UUID documentId,
            String filename,
            ProcessingOutcome outcome,
            int segmentsExtracted,
            String message
    ) {
    }

    public record TenderProcessingSummary(
            UUID tenderId,
            TenderStatus status,
            int processedDocuments,
            int partialDocuments,
            int failedDocuments,
            int skippedDocuments,
            int totalSegmentsExtracted,
            List<DocumentProcessingSummaryItem> documents
    ) {
    }
}

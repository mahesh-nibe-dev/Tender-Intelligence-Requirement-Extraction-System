package com.analyzertensor.tis.orchestration;

import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.persistence.repository.ExtractedContentRepository;
import com.analyzertensor.tis.persistence.repository.SourceReferenceRepository;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.processing.model.NormalizedContentSegment;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists extracted content segments and source references inside isolated per-document
 * transactions so persistence failures do not corrupt sibling documents.
 */
@Service
public class DocumentProcessingPersistenceService {

    private final TenderRepository tenderRepository;
    private final TenderDocumentRepository tenderDocumentRepository;
    private final SourceReferenceRepository sourceReferenceRepository;
    private final ExtractedContentRepository extractedContentRepository;
    private final ObjectMapper objectMapper;

    public DocumentProcessingPersistenceService(
            TenderRepository tenderRepository,
            TenderDocumentRepository tenderDocumentRepository,
            SourceReferenceRepository sourceReferenceRepository,
            ExtractedContentRepository extractedContentRepository,
            ObjectMapper objectMapper) {
        this.tenderRepository = tenderRepository;
        this.tenderDocumentRepository = tenderDocumentRepository;
        this.sourceReferenceRepository = sourceReferenceRepository;
        this.extractedContentRepository = extractedContentRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int persistProcessingOutcome(
            UUID tenderId,
            UUID documentId,
            DocumentProcessingStatus status,
            Integer pageCount,
            List<NormalizedContentSegment> segments,
            String errorSummary) {
        TenderEntity tender = tenderRepository.findById(tenderId)
                .orElseThrow(() -> new TenderNotFoundException(tenderId));
        TenderDocumentEntity document = tenderDocumentRepository.findById(documentId)
                .orElseThrow(() -> new IllegalStateException("Document not found: " + documentId));

        extractedContentRepository.deleteByDocumentId(documentId);
        sourceReferenceRepository.deleteByDocumentId(documentId);

        List<SourceReferenceEntity> sourceRefs = new ArrayList<>(segments.size());
        List<ExtractedContentEntity> contents = new ArrayList<>(segments.size());

        for (int idx = 0; idx < segments.size(); idx++) {
            NormalizedContentSegment seg = segments.get(idx);
            SourceReferenceEntity sourceRef = new SourceReferenceEntity(
                    UUID.randomUUID(),
                    tender,
                    document,
                    seg.sourceType(),
                    seg.pageNumber(),
                    seg.sectionName(),
                    null,
                    seg.tableIndex(),
                    seg.rowIndex(),
                    seg.columnIndex(),
                    seg.worksheetName(),
                    seg.cellCoordinate(),
                    seg.rawExcerpt(),
                    seg.confidence()
            );
            sourceRefs.add(sourceRef);

            ExtractedContentEntity content = new ExtractedContentEntity(
                    UUID.randomUUID(),
                    tender,
                    document,
                    sourceRef,
                    seg.contentType(),
                    seg.extractionMethod(),
                    seg.processingStatus(),
                    idx + 1,
                    seg.extractedText(),
                    serializePayload(seg),
                    seg.extractionMethod().name().contains("OCR")
            );
            contents.add(content);
        }

        if (!sourceRefs.isEmpty()) {
            sourceReferenceRepository.saveAll(sourceRefs);
            extractedContentRepository.saveAll(contents);
        }

        IngestionStatus nextIngestionStatus = status == DocumentProcessingStatus.FAILED
                ? IngestionStatus.INGESTED
                : IngestionStatus.PROCESSED;

        tenderDocumentRepository.updateProcessingOutcome(
                documentId,
                status,
                nextIngestionStatus,
                pageCount,
                errorSummary,
                Instant.now()
        );
        return contents.size();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claimDocumentForProcessing(UUID documentId) {
        return tenderDocumentRepository.claimDocumentForProcessing(documentId) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void updateTenderProcessingState(
            UUID tenderId,
            TenderStatus status,
            String processingStage,
            String errorMessage,
            Instant updatedAt,
            Instant completedAt) {
        tenderRepository.updateProcessingState(
                tenderId,
                status,
                processingStage,
                errorMessage,
                updatedAt,
                completedAt
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markDocumentFailedSafely(UUID documentId, String errorReason) {
        tenderDocumentRepository.markProcessingFailed(documentId, errorReason, Instant.now());
    }

    private String serializePayload(NormalizedContentSegment segment) {
        if (segment.structuredPayload() == null || segment.structuredPayload().isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(segment.structuredPayload());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize structured content payload", ex);
        }
    }
}

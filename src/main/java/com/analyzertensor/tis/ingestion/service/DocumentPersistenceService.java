package com.analyzertensor.tis.ingestion.service;

import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists individual document ingestion records in isolated transactions so one file failure
 * never rolls back sibling uploads in the same batch.
 */
@Service
public class DocumentPersistenceService {

    private final TenderRepository tenderRepository;
    private final TenderDocumentRepository tenderDocumentRepository;

    public DocumentPersistenceService(
            TenderRepository tenderRepository,
            TenderDocumentRepository tenderDocumentRepository) {
        this.tenderRepository = tenderRepository;
        this.tenderDocumentRepository = tenderDocumentRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public TenderDocumentEntity saveIngestedDocument(
            UUID tenderId,
            UUID documentId,
            String originalFilename,
            String fileExtension,
            String contentType,
            long fileSizeBytes,
            String sha256Checksum,
            String storageKey) {
        TenderEntity tender = tenderRepository.findById(tenderId)
                .orElseThrow(() -> new TenderNotFoundException(tenderId));

        Instant now = Instant.now();
        TenderDocumentEntity entity = new TenderDocumentEntity(
                documentId,
                tender,
                originalFilename,
                fileExtension,
                contentType,
                fileSizeBytes,
                sha256Checksum,
                sha256Checksum,
                storageKey,
                DocumentRole.UNKNOWN,
                null,
                IngestionStatus.INGESTED,
                null,
                now
        );

        TenderDocumentEntity saved = tenderDocumentRepository.saveAndFlush(entity);
        tenderRepository.transitionStatusIfExpected(
                tenderId,
                TenderStatus.CREATED,
                TenderStatus.INGESTED,
                now
        );
        return saved;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public TenderDocumentEntity saveRejectedOrDuplicateDocument(
            UUID tenderId,
            UUID documentId,
            String originalFilename,
            String fileExtension,
            String contentType,
            long fileSizeBytes,
            String sha256Checksum,
            IngestionStatus status,
            String reason) {
        TenderEntity tender = tenderRepository.findById(tenderId)
                .orElseThrow(() -> new TenderNotFoundException(tenderId));

        String safeExtension = (fileExtension == null || fileExtension.isBlank()) ? "unknown" : fileExtension;
        String truncatedExtension = safeExtension.length() > 16 ? safeExtension.substring(0, 16) : safeExtension;
        String safeMime = (contentType == null || contentType.isBlank()) ? "application/octet-stream" : contentType;
        String truncatedMime = safeMime.length() > 128 ? safeMime.substring(0, 128) : safeMime;

        TenderDocumentEntity entity = new TenderDocumentEntity(
                documentId,
                tender,
                originalFilename,
                truncatedExtension,
                truncatedMime,
                Math.max(0L, fileSizeBytes),
                sha256Checksum,
                null,
                null,
                DocumentRole.UNKNOWN,
                null,
                status,
                reason,
                Instant.now()
        );
        return tenderDocumentRepository.saveAndFlush(entity);
    }
}

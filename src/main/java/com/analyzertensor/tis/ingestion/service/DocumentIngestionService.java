package com.analyzertensor.tis.ingestion.service;

import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.exception.IngestionValidationException;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.ingestion.config.IngestionProperties;
import com.analyzertensor.tis.ingestion.service.FileValidationService.ValidationOutcome;
import com.analyzertensor.tis.ingestion.storage.FileStorageService;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Orchestrates multi-file tender document validation, deduplication, storage, and metadata persistence.
 */
@Service
public class DocumentIngestionService {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestionService.class);

    private final TenderRepository tenderRepository;
    private final TenderDocumentRepository tenderDocumentRepository;
    private final FileValidationService fileValidationService;
    private final FileStorageService fileStorageService;
    private final DocumentPersistenceService documentPersistenceService;
    private final IngestionProperties ingestionProperties;

    public DocumentIngestionService(
            TenderRepository tenderRepository,
            TenderDocumentRepository tenderDocumentRepository,
            FileValidationService fileValidationService,
            FileStorageService fileStorageService,
            DocumentPersistenceService documentPersistenceService,
            IngestionProperties ingestionProperties) {
        this.tenderRepository = tenderRepository;
        this.tenderDocumentRepository = tenderDocumentRepository;
        this.fileValidationService = fileValidationService;
        this.fileStorageService = fileStorageService;
        this.documentPersistenceService = documentPersistenceService;
        this.ingestionProperties = ingestionProperties;
    }

    public IngestionBatchResult ingestFiles(UUID tenderId, List<MultipartFile> files) {
        if (!tenderRepository.existsById(tenderId)) {
            throw new TenderNotFoundException(tenderId);
        }
        if (files == null || files.isEmpty()) {
            throw new IngestionValidationException("At least one file must be provided for upload.");
        }
        if (files.size() > ingestionProperties.getMaxFilesPerRequest()) {
            throw new IngestionValidationException(
                    "Maximum " + ingestionProperties.getMaxFilesPerRequest() + " files allowed per request.");
        }

        List<IngestedDocumentResult> results = new ArrayList<>(files.size());
        int acceptedCount = 0;
        int duplicateCount = 0;
        int failedCount = 0;

        for (MultipartFile file : files) {
            IngestedDocumentResult itemResult = ingestSingleFile(tenderId, file);
            results.add(itemResult);
            switch (itemResult.ingestionStatus()) {
                case INGESTED, PROCESSED -> acceptedCount++;
                case DUPLICATE_SKIPPED -> duplicateCount++;
                case UNSUPPORTED, FAILED -> failedCount++;
            }
        }

        return new IngestionBatchResult(
                tenderId,
                acceptedCount,
                duplicateCount,
                failedCount,
                results
        );
    }

    private IngestedDocumentResult ingestSingleFile(UUID tenderId, MultipartFile file) {
        ValidationOutcome outcome = fileValidationService.validate(file);
        if (outcome instanceof ValidationOutcome.Invalid invalid) {
            UUID auditId = UUID.randomUUID();
            TenderDocumentEntity savedAudit = persistAuditSafely(
                    tenderId,
                    auditId,
                    invalid.filename(),
                    invalid.extension(),
                    invalid.contentType(),
                    invalid.fileSizeBytes(),
                    invalid.sha256Checksum(),
                    invalid.failureStatus(),
                    invalid.reason()
            );
            return new IngestedDocumentResult(
                    savedAudit != null ? savedAudit.getId() : auditId,
                    invalid.filename(),
                    invalid.extension(),
                    invalid.contentType(),
                    invalid.fileSizeBytes(),
                    invalid.sha256Checksum(),
                    invalid.failureStatus(),
                    null,
                    invalid.reason(),
                    savedAudit != null ? savedAudit.getUploadedAt() : Instant.now()
            );
        }

        ValidationOutcome.Valid valid = (ValidationOutcome.Valid) outcome;
        Optional<TenderDocumentEntity> existingDuplicate = tenderDocumentRepository
                .findByTenderIdAndActiveChecksum(tenderId, valid.sha256Checksum());

        if (existingDuplicate.isPresent()) {
            return recordDuplicate(tenderId, valid, existingDuplicate.get().getId());
        }

        UUID documentId = UUID.randomUUID();
        String storageKey = null;
        try {
            storageKey = fileStorageService.store(
                    tenderId,
                    documentId,
                    valid.format().canonicalExtension(),
                    valid.content()
            );
        } catch (RuntimeException ex) {
            log.warn("Storage failure for tender {} document {}: {}", tenderId, valid.filename(), ex.getMessage());
            String failureMsg = "Failed to store document artifact.";
            UUID auditId = UUID.randomUUID();
            TenderDocumentEntity savedFailure = persistAuditSafely(
                    tenderId,
                    auditId,
                    valid.filename(),
                    valid.extension(),
                    valid.canonicalContentType(),
                    valid.content().length,
                    valid.sha256Checksum(),
                    IngestionStatus.FAILED,
                    failureMsg
            );
            return new IngestedDocumentResult(
                    savedFailure != null ? savedFailure.getId() : auditId,
                    valid.filename(),
                    valid.extension(),
                    valid.canonicalContentType(),
                    valid.content().length,
                    valid.sha256Checksum(),
                    IngestionStatus.FAILED,
                    null,
                    failureMsg,
                    savedFailure != null ? savedFailure.getUploadedAt() : Instant.now()
            );
        }

        try {
            TenderDocumentEntity saved = documentPersistenceService.saveIngestedDocument(
                    tenderId,
                    documentId,
                    valid.filename(),
                    valid.extension(),
                    valid.canonicalContentType(),
                    valid.content().length,
                    valid.sha256Checksum(),
                    storageKey
            );
            return new IngestedDocumentResult(
                    saved.getId(),
                    saved.getOriginalFilename(),
                    saved.getFileExtension(),
                    saved.getContentType(),
                    saved.getFileSizeBytes(),
                    saved.getSha256Checksum(),
                    saved.getIngestionStatus(),
                    null,
                    "Accepted",
                    saved.getUploadedAt()
            );
        } catch (DataIntegrityViolationException ex) {
            fileStorageService.deleteIfExists(storageKey);
            UUID originalDocId = tenderDocumentRepository
                    .findByTenderIdAndActiveChecksum(tenderId, valid.sha256Checksum())
                    .map(TenderDocumentEntity::getId)
                    .orElse(null);
            log.info("Concurrent duplicate upload detected for tender {} checksum {}", tenderId, valid.sha256Checksum());
            return recordDuplicate(tenderId, valid, originalDocId);
        } catch (RuntimeException ex) {
            fileStorageService.deleteIfExists(storageKey);
            log.error("Database persistence failed for tender {} document {}: {}",
                    tenderId, valid.filename(), ex.getMessage());
            String failureMsg = "Failed to persist document metadata.";
            return new IngestedDocumentResult(
                    null,
                    valid.filename(),
                    valid.extension(),
                    valid.canonicalContentType(),
                    valid.content().length,
                    valid.sha256Checksum(),
                    IngestionStatus.FAILED,
                    null,
                    failureMsg,
                    Instant.now()
            );
        }
    }

    private IngestedDocumentResult recordDuplicate(
            UUID tenderId,
            ValidationOutcome.Valid valid,
            UUID duplicateOfDocumentId) {
        String reason = duplicateOfDocumentId != null
                ? "Duplicate of existing document " + duplicateOfDocumentId + " in this tender."
                : "Duplicate document already exists in this tender.";

        UUID auditId = UUID.randomUUID();
        TenderDocumentEntity savedDuplicate = persistAuditSafely(
                tenderId,
                auditId,
                valid.filename(),
                valid.extension(),
                valid.canonicalContentType(),
                valid.content().length,
                valid.sha256Checksum(),
                IngestionStatus.DUPLICATE_SKIPPED,
                reason
        );
        return new IngestedDocumentResult(
                savedDuplicate != null ? savedDuplicate.getId() : auditId,
                valid.filename(),
                valid.extension(),
                valid.canonicalContentType(),
                valid.content().length,
                valid.sha256Checksum(),
                IngestionStatus.DUPLICATE_SKIPPED,
                duplicateOfDocumentId,
                reason,
                savedDuplicate != null ? savedDuplicate.getUploadedAt() : Instant.now()
        );
    }

    private TenderDocumentEntity persistAuditSafely(
            UUID tenderId,
            UUID documentId,
            String filename,
            String extension,
            String contentType,
            long sizeBytes,
            String checksum,
            IngestionStatus status,
            String reason) {
        try {
            return documentPersistenceService.saveRejectedOrDuplicateDocument(
                    tenderId,
                    documentId,
                    filename,
                    extension,
                    contentType,
                    sizeBytes,
                    checksum,
                    status,
                    reason
            );
        } catch (RuntimeException ex) {
            log.warn("Could not persist audit metadata for rejected/duplicate document {}: {}",
                    filename, ex.getMessage());
            return null;
        }
    }

    public record IngestionBatchResult(
            UUID tenderId,
            int acceptedCount,
            int duplicateCount,
            int failedCount,
            List<IngestedDocumentResult> documents
    ) {
    }

    public record IngestedDocumentResult(
            UUID documentId,
            String filename,
            String extension,
            String contentType,
            long sizeBytes,
            String sha256Checksum,
            IngestionStatus ingestionStatus,
            UUID duplicateOfDocumentId,
            String message,
            Instant uploadedAt
    ) {
    }
}

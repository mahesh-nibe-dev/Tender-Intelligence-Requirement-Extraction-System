package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity representing metadata, ingestion status, and processing state of a tender document.
 */
@Entity
@Table(
        name = "tender_documents",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_tender_doc_active_checksum",
                        columnNames = {"tender_id", "active_checksum"}
                )
        }
)
public class TenderDocumentEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tender_id", nullable = false, updatable = false)
    private TenderEntity tender;

    @Column(name = "original_filename", nullable = false, length = 512)
    private String originalFilename;

    @Column(name = "file_extension", nullable = false, length = 16)
    private String fileExtension;

    @Column(name = "content_type", nullable = false, length = 128)
    private String contentType;

    @Column(name = "file_size_bytes", nullable = false)
    private long fileSizeBytes;

    @Column(name = "sha256_checksum", length = 64)
    private String sha256Checksum;

    @Column(name = "active_checksum", length = 64)
    private String activeChecksum;

    @Column(name = "storage_key", length = 1024)
    private String storageKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_role", nullable = false, length = 48)
    private DocumentRole documentRole;

    @Column(name = "precedence_rank")
    private Short precedenceRank;

    @Column(name = "corrigendum_sequence")
    private Integer corrigendumSequence;

    @Column(name = "page_count")
    private Integer pageCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "ingestion_status", nullable = false, length = 32)
    private IngestionStatus ingestionStatus;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Enumerated(EnumType.STRING)
    @Column(name = "processing_status", nullable = false, length = 32)
    private DocumentProcessingStatus processingStatus;

    @Column(name = "processing_error", columnDefinition = "TEXT")
    private String processingError;

    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private Instant uploadedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    protected TenderDocumentEntity() {
    }

    public TenderDocumentEntity(
            UUID id,
            TenderEntity tender,
            String originalFilename,
            String fileExtension,
            String contentType,
            long fileSizeBytes,
            String sha256Checksum,
            String activeChecksum,
            String storageKey,
            DocumentRole documentRole,
            Short precedenceRank,
            IngestionStatus ingestionStatus,
            String failureReason,
            Instant uploadedAt) {
        this.id = id;
        this.tender = tender;
        this.originalFilename = originalFilename;
        this.fileExtension = fileExtension;
        this.contentType = contentType;
        this.fileSizeBytes = fileSizeBytes;
        this.sha256Checksum = sha256Checksum;
        this.activeChecksum = activeChecksum;
        this.storageKey = storageKey;
        this.documentRole = documentRole;
        this.precedenceRank = precedenceRank;
        this.ingestionStatus = ingestionStatus;
        this.failureReason = failureReason;
        this.processingStatus = DocumentProcessingStatus.PENDING;
        this.uploadedAt = uploadedAt;
    }

    public UUID getId() {
        return id;
    }

    public TenderEntity getTender() {
        return tender;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getFileExtension() {
        return fileExtension;
    }

    public String getContentType() {
        return contentType;
    }

    public long getFileSizeBytes() {
        return fileSizeBytes;
    }

    public String getSha256Checksum() {
        return sha256Checksum;
    }

    public String getActiveChecksum() {
        return activeChecksum;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public DocumentRole getDocumentRole() {
        return documentRole;
    }

    public void setDocumentRole(DocumentRole documentRole) {
        this.documentRole = documentRole;
    }

    public Short getPrecedenceRank() {
        return precedenceRank;
    }

    public void setPrecedenceRank(Short precedenceRank) {
        this.precedenceRank = precedenceRank;
    }

    public Integer getCorrigendumSequence() {
        return corrigendumSequence;
    }

    public void setCorrigendumSequence(Integer corrigendumSequence) {
        this.corrigendumSequence = corrigendumSequence;
    }

    public Integer getPageCount() {
        return pageCount;
    }

    public IngestionStatus getIngestionStatus() {
        return ingestionStatus;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public DocumentProcessingStatus getProcessingStatus() {
        return processingStatus;
    }

    public String getProcessingError() {
        return processingError;
    }

    public Instant getUploadedAt() {
        return uploadedAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}

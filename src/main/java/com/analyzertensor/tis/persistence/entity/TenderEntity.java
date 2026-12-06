package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.TenderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity representing a tender workspace and processing lifecycle.
 */
@Entity
@Table(name = "tenders")
public class TenderEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "tender_reference_number", length = 128)
    private String tenderReferenceNumber;

    @Column(name = "title", length = 512)
    private String title;

    @Column(name = "issuing_authority", length = 256)
    private String issuingAuthority;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private TenderStatus status;

    @Column(name = "processing_stage", length = 64)
    private String processingStage;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected TenderEntity() {
    }

    public TenderEntity(
            UUID id,
            String tenderReferenceNumber,
            String title,
            String issuingAuthority,
            TenderStatus status,
            Instant createdAt,
            Instant updatedAt) {
        this.id = id;
        this.tenderReferenceNumber = tenderReferenceNumber;
        this.title = title;
        this.issuingAuthority = issuingAuthority;
        this.status = status;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() {
        return id;
    }

    public String getTenderReferenceNumber() {
        return tenderReferenceNumber;
    }

    public String getTitle() {
        return title;
    }

    public String getIssuingAuthority() {
        return issuingAuthority;
    }

    public TenderStatus getStatus() {
        return status;
    }

    public void setStatus(TenderStatus status) {
        this.status = status;
    }

    public String getProcessingStage() {
        return processingStage;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}

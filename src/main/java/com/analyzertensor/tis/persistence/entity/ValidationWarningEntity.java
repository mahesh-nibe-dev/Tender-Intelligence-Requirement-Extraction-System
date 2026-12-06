package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * Persisted extraction or validation warning preserving traceable evidence references.
 */
@Entity
@Table(name = "validation_warnings")
public class ValidationWarningEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tender_id", nullable = false, updatable = false)
    private TenderEntity tender;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 16)
    private WarningSeverity severity;

    @Enumerated(EnumType.STRING)
    @Column(name = "warning_type", nullable = false, length = 48)
    private WarningType warningType;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", length = 32)
    private ExtractedValueTargetType targetType;

    @Column(name = "target_id")
    private UUID targetId;

    @Column(name = "message", nullable = false, columnDefinition = "TEXT")
    private String message;

    @Column(name = "details_json", columnDefinition = "TEXT")
    private String detailsJson;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "primary_source_reference_id")
    private SourceReferenceEntity primarySourceReference;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "secondary_source_reference_id")
    private SourceReferenceEntity secondarySourceReference;

    protected ValidationWarningEntity() {
    }

    public ValidationWarningEntity(
            UUID id,
            TenderEntity tender,
            WarningSeverity severity,
            WarningType warningType,
            ExtractedValueTargetType targetType,
            UUID targetId,
            String message,
            String detailsJson,
            SourceReferenceEntity primarySourceReference,
            SourceReferenceEntity secondarySourceReference) {
        this.id = id;
        this.tender = tender;
        this.severity = severity;
        this.warningType = warningType;
        this.targetType = targetType;
        this.targetId = targetId;
        this.message = message;
        this.detailsJson = detailsJson;
        this.primarySourceReference = primarySourceReference;
        this.secondarySourceReference = secondarySourceReference;
    }

    public UUID getId() {
        return id;
    }

    public TenderEntity getTender() {
        return tender;
    }

    public WarningSeverity getSeverity() {
        return severity;
    }

    public WarningType getWarningType() {
        return warningType;
    }

    public ExtractedValueTargetType getTargetType() {
        return targetType;
    }

    public UUID getTargetId() {
        return targetId;
    }

    public String getMessage() {
        return message;
    }

    public String getDetailsJson() {
        return detailsJson;
    }

    public SourceReferenceEntity getPrimarySourceReference() {
        return primarySourceReference;
    }

    public SourceReferenceEntity getSecondarySourceReference() {
        return secondarySourceReference;
    }
}

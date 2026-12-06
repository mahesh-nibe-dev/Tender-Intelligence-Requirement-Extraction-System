package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.AmendmentAction;
import com.analyzertensor.tis.common.enums.AmendmentAssociationStatus;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Individual amendment, clarification, or withdrawal item extracted from a corrigendum and linked
 * to its target tender requirement.
 */
@Entity
@Table(name = "amendment_items")
public class AmendmentItemEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tender_id", nullable = false, updatable = false)
    private TenderEntity tender;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "corrigendum_id", nullable = false, updatable = false)
    private CorrigendumEntity corrigendum;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_reference_id")
    private SourceReferenceEntity sourceReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "amendment_action", nullable = false, length = 32)
    private AmendmentAction amendmentAction;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", length = 32)
    private ExtractedValueTargetType targetType;

    @Column(name = "target_id")
    private UUID targetId;

    @Column(name = "target_pump_tag", length = 128)
    private String targetPumpTag;

    @Column(name = "target_pump_name", length = 256)
    private String targetPumpName;

    @Column(name = "target_parameter_name", length = 128)
    private String targetParameterName;

    @Column(name = "target_clause_reference", length = 128)
    private String targetClauseReference;

    @Column(name = "original_text_excerpt", nullable = false, columnDefinition = "TEXT")
    private String originalTextExcerpt;

    @Column(name = "revised_raw_value", columnDefinition = "TEXT")
    private String revisedRawValue;

    @Column(name = "revised_normalized_value", columnDefinition = "TEXT")
    private String revisedNormalizedValue;

    @Column(name = "revised_unit", length = 64)
    private String revisedUnit;

    @Column(name = "clarification_notes", columnDefinition = "TEXT")
    private String clarificationNotes;

    @Enumerated(EnumType.STRING)
    @Column(name = "association_status", nullable = false, length = 32)
    private AmendmentAssociationStatus associationStatus;

    @Column(name = "association_confidence", precision = 5, scale = 4)
    private BigDecimal associationConfidence;

    @Column(name = "association_evidence", columnDefinition = "TEXT")
    private String associationEvidence;

    @Column(name = "generated_value_id")
    private UUID generatedValueId;

    protected AmendmentItemEntity() {
    }

    public AmendmentItemEntity(
            UUID id,
            TenderEntity tender,
            CorrigendumEntity corrigendum,
            SourceReferenceEntity sourceReference,
            AmendmentAction amendmentAction,
            ExtractedValueTargetType targetType,
            UUID targetId,
            String targetPumpTag,
            String targetPumpName,
            String targetParameterName,
            String targetClauseReference,
            String originalTextExcerpt,
            String revisedRawValue,
            String revisedNormalizedValue,
            String revisedUnit,
            String clarificationNotes,
            AmendmentAssociationStatus associationStatus,
            BigDecimal associationConfidence,
            String associationEvidence,
            UUID generatedValueId) {
        this.id = id;
        this.tender = tender;
        this.corrigendum = corrigendum;
        this.sourceReference = sourceReference;
        this.amendmentAction = amendmentAction;
        this.targetType = targetType;
        this.targetId = targetId;
        this.targetPumpTag = targetPumpTag;
        this.targetPumpName = targetPumpName;
        this.targetParameterName = targetParameterName;
        this.targetClauseReference = targetClauseReference;
        this.originalTextExcerpt = originalTextExcerpt;
        this.revisedRawValue = revisedRawValue;
        this.revisedNormalizedValue = revisedNormalizedValue;
        this.revisedUnit = revisedUnit;
        this.clarificationNotes = clarificationNotes;
        this.associationStatus = associationStatus;
        this.associationConfidence = associationConfidence;
        this.associationEvidence = associationEvidence;
        this.generatedValueId = generatedValueId;
    }

    public UUID getId() {
        return id;
    }

    public TenderEntity getTender() {
        return tender;
    }

    public CorrigendumEntity getCorrigendum() {
        return corrigendum;
    }

    public SourceReferenceEntity getSourceReference() {
        return sourceReference;
    }

    public AmendmentAction getAmendmentAction() {
        return amendmentAction;
    }

    public ExtractedValueTargetType getTargetType() {
        return targetType;
    }

    public UUID getTargetId() {
        return targetId;
    }

    public String getTargetPumpTag() {
        return targetPumpTag;
    }

    public String getTargetPumpName() {
        return targetPumpName;
    }

    public String getTargetParameterName() {
        return targetParameterName;
    }

    public String getTargetClauseReference() {
        return targetClauseReference;
    }

    public String getOriginalTextExcerpt() {
        return originalTextExcerpt;
    }

    public String getRevisedRawValue() {
        return revisedRawValue;
    }

    public String getRevisedNormalizedValue() {
        return revisedNormalizedValue;
    }

    public String getRevisedUnit() {
        return revisedUnit;
    }

    public String getClarificationNotes() {
        return clarificationNotes;
    }

    public AmendmentAssociationStatus getAssociationStatus() {
        return associationStatus;
    }

    public BigDecimal getAssociationConfidence() {
        return associationConfidence;
    }

    public String getAssociationEvidence() {
        return associationEvidence;
    }

    public UUID getGeneratedValueId() {
        return generatedValueId;
    }

    public void setTargetId(UUID targetId) {
        this.targetId = targetId;
    }

    public void setAssociationStatus(AmendmentAssociationStatus associationStatus) {
        this.associationStatus = associationStatus;
    }

    public void setGeneratedValueId(UUID generatedValueId) {
        this.generatedValueId = generatedValueId;
    }
}

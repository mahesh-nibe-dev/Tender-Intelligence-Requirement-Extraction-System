package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.ResolutionState;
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
 * Immutable value ledger storing original, normalized, effective, and conflicting extracted values.
 */
@Entity
@Table(name = "extracted_values")
public class ExtractedValueEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tender_id", nullable = false, updatable = false)
    private TenderEntity tender;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_reference_id")
    private SourceReferenceEntity sourceReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 32)
    private ExtractedValueTargetType targetType;

    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    @Column(name = "raw_value", nullable = false, columnDefinition = "TEXT")
    private String rawValue;

    @Column(name = "normalized_value", columnDefinition = "TEXT")
    private String normalizedValue;

    @Column(name = "normalized_numeric", precision = 18, scale = 6)
    private BigDecimal normalizedNumeric;

    @Column(name = "unit_original", length = 64)
    private String unitOriginal;

    @Column(name = "unit_normalized", length = 64)
    private String unitNormalized;

    @Enumerated(EnumType.STRING)
    @Column(name = "extraction_status", nullable = false, length = 32)
    private ExtractionValueStatus extractionStatus;

    @Column(name = "precedence_rank")
    private Short precedenceRank;

    @Enumerated(EnumType.STRING)
    @Column(name = "resolution_state", nullable = false, length = 24)
    private ResolutionState resolutionState;

    @Column(name = "supersedes_value_id")
    private UUID supersedesValueId;

    @Column(name = "corrigendum_id")
    private UUID corrigendumId;

    @Column(name = "confidence", precision = 5, scale = 4)
    private BigDecimal confidence;

    @Column(name = "evidence_text", columnDefinition = "TEXT")
    private String evidenceText;

    @Column(name = "interpretation_notes", columnDefinition = "TEXT")
    private String interpretationNotes;

    protected ExtractedValueEntity() {
    }

    public ExtractedValueEntity(
            UUID id,
            TenderEntity tender,
            SourceReferenceEntity sourceReference,
            ExtractedValueTargetType targetType,
            UUID targetId,
            String rawValue,
            String normalizedValue,
            BigDecimal normalizedNumeric,
            String unitOriginal,
            String unitNormalized,
            ExtractionValueStatus extractionStatus,
            Short precedenceRank,
            ResolutionState resolutionState,
            UUID supersedesValueId,
            BigDecimal confidence,
            String evidenceText,
            String interpretationNotes) {
        this.id = id;
        this.tender = tender;
        this.sourceReference = sourceReference;
        this.targetType = targetType;
        this.targetId = targetId;
        this.rawValue = rawValue;
        this.normalizedValue = normalizedValue;
        this.normalizedNumeric = normalizedNumeric;
        this.unitOriginal = unitOriginal;
        this.unitNormalized = unitNormalized;
        this.extractionStatus = extractionStatus;
        this.precedenceRank = precedenceRank;
        this.resolutionState = resolutionState;
        this.supersedesValueId = supersedesValueId;
        this.confidence = confidence;
        this.evidenceText = evidenceText;
        this.interpretationNotes = interpretationNotes;
    }

    public UUID getId() {
        return id;
    }

    public TenderEntity getTender() {
        return tender;
    }

    public SourceReferenceEntity getSourceReference() {
        return sourceReference;
    }

    public ExtractedValueTargetType getTargetType() {
        return targetType;
    }

    public UUID getTargetId() {
        return targetId;
    }

    public String getRawValue() {
        return rawValue;
    }

    public String getNormalizedValue() {
        return normalizedValue;
    }

    public BigDecimal getNormalizedNumeric() {
        return normalizedNumeric;
    }

    public String getUnitOriginal() {
        return unitOriginal;
    }

    public String getUnitNormalized() {
        return unitNormalized;
    }

    public ExtractionValueStatus getExtractionStatus() {
        return extractionStatus;
    }

    public Short getPrecedenceRank() {
        return precedenceRank;
    }

    public ResolutionState getResolutionState() {
        return resolutionState;
    }

    public UUID getSupersedesValueId() {
        return supersedesValueId;
    }

    public UUID getCorrigendumId() {
        return corrigendumId;
    }

    public void setCorrigendumId(UUID corrigendumId) {
        this.corrigendumId = corrigendumId;
    }

    public void setPrecedenceRank(Short precedenceRank) {
        this.precedenceRank = precedenceRank;
    }

    public void setResolutionState(ResolutionState resolutionState) {
        this.resolutionState = resolutionState;
    }

    public void setSupersedesValueId(UUID supersedesValueId) {
        this.supersedesValueId = supersedesValueId;
    }

    public void setInterpretationNotes(String interpretationNotes) {
        this.interpretationNotes = interpretationNotes;
    }

    public void setExtractionStatus(ExtractionValueStatus extractionStatus) {
        this.extractionStatus = extractionStatus;
    }

    public BigDecimal getConfidence() {
        return confidence;
    }

    public String getEvidenceText() {
        return evidenceText;
    }

    public String getInterpretationNotes() {
        return interpretationNotes;
    }
}

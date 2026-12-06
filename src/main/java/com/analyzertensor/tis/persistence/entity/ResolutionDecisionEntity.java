package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ResolutionDecisionStatus;
import com.analyzertensor.tis.common.enums.ResolutionRule;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Explainable audit record capturing why an effective value was selected or why a conflict remains.
 */
@Entity
@Table(name = "resolution_decisions")
public class ResolutionDecisionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tender_id", nullable = false, updatable = false)
    private TenderEntity tender;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 32)
    private ExtractedValueTargetType targetType;

    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    @Column(name = "logical_requirement_label", nullable = false, length = 512)
    private String logicalRequirementLabel;

    @Enumerated(EnumType.STRING)
    @Column(name = "resolution_status", nullable = false, length = 32)
    private ResolutionDecisionStatus resolutionStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_applied", nullable = false, length = 64)
    private ResolutionRule ruleApplied;

    @Column(name = "selected_effective_value_id")
    private UUID selectedEffectiveValueId;

    @Column(name = "previous_effective_value_id")
    private UUID previousEffectiveValueId;

    @Column(name = "candidate_value_ids_json", nullable = false, columnDefinition = "TEXT")
    private String candidateValueIdsJson;

    @Column(name = "precedence_comparison", columnDefinition = "TEXT")
    private String precedenceComparison;

    @Column(name = "amendment_relationship", columnDefinition = "TEXT")
    private String amendmentRelationship;

    @Column(name = "explanation", nullable = false, columnDefinition = "TEXT")
    private String explanation;

    @Column(name = "ambiguity_notes", columnDefinition = "TEXT")
    private String ambiguityNotes;

    @Column(name = "resolved_at", nullable = false)
    private Instant resolvedAt;

    protected ResolutionDecisionEntity() {
    }

    public ResolutionDecisionEntity(
            UUID id,
            TenderEntity tender,
            ExtractedValueTargetType targetType,
            UUID targetId,
            String logicalRequirementLabel,
            ResolutionDecisionStatus resolutionStatus,
            ResolutionRule ruleApplied,
            UUID selectedEffectiveValueId,
            UUID previousEffectiveValueId,
            String candidateValueIdsJson,
            String precedenceComparison,
            String amendmentRelationship,
            String explanation,
            String ambiguityNotes,
            Instant resolvedAt) {
        this.id = id;
        this.tender = tender;
        this.targetType = targetType;
        this.targetId = targetId;
        this.logicalRequirementLabel = logicalRequirementLabel;
        this.resolutionStatus = resolutionStatus;
        this.ruleApplied = ruleApplied;
        this.selectedEffectiveValueId = selectedEffectiveValueId;
        this.previousEffectiveValueId = previousEffectiveValueId;
        this.candidateValueIdsJson = candidateValueIdsJson;
        this.precedenceComparison = precedenceComparison;
        this.amendmentRelationship = amendmentRelationship;
        this.explanation = explanation;
        this.ambiguityNotes = ambiguityNotes;
        this.resolvedAt = resolvedAt;
    }

    public UUID getId() {
        return id;
    }

    public TenderEntity getTender() {
        return tender;
    }

    public ExtractedValueTargetType getTargetType() {
        return targetType;
    }

    public UUID getTargetId() {
        return targetId;
    }

    public String getLogicalRequirementLabel() {
        return logicalRequirementLabel;
    }

    public ResolutionDecisionStatus getResolutionStatus() {
        return resolutionStatus;
    }

    public ResolutionRule getRuleApplied() {
        return ruleApplied;
    }

    public UUID getSelectedEffectiveValueId() {
        return selectedEffectiveValueId;
    }

    public UUID getPreviousEffectiveValueId() {
        return previousEffectiveValueId;
    }

    public String getCandidateValueIdsJson() {
        return candidateValueIdsJson;
    }

    public String getPrecedenceComparison() {
        return precedenceComparison;
    }

    public String getAmendmentRelationship() {
        return amendmentRelationship;
    }

    public String getExplanation() {
        return explanation;
    }

    public String getAmbiguityNotes() {
        return ambiguityNotes;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }
}

package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.BidderApplicability;
import com.analyzertensor.tis.common.enums.RequirementLevel;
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
import java.math.BigDecimal;
import java.util.UUID;

/**
 * JPA entity representing a required, conditional, or optional submission document
 * identified within a tender pack.
 */
@Entity
@Table(
        name = "bid_document_requirements",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_bid_doc_req_code", columnNames = {"tender_id", "requirement_code"})
        }
)
public class BidDocumentRequirementEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tender_id", nullable = false, updatable = false)
    private TenderEntity tender;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bid_condition_id")
    private BidConditionEntity bidCondition;

    @Column(name = "requirement_code", nullable = false, length = 64)
    private String requirementCode;

    @Column(name = "document_name", nullable = false, length = 256)
    private String documentName;

    @Column(name = "purpose", length = 512)
    private String purpose;

    @Enumerated(EnumType.STRING)
    @Column(name = "requirement_level", nullable = false, length = 24)
    private RequirementLevel requirementLevel;

    @Enumerated(EnumType.STRING)
    @Column(name = "applicable_bidder_category", nullable = false, length = 32)
    private BidderApplicability applicableBidderCategory;

    @Column(name = "related_criterion", length = 256)
    private String relatedCriterion;

    @Column(name = "issuing_authority", length = 256)
    private String issuingAuthority;

    @Column(name = "submission_stage", length = 128)
    private String submissionStage;

    @Column(name = "clause_number", length = 64)
    private String clauseNumber;

    @Column(name = "original_wording", nullable = false, columnDefinition = "TEXT")
    private String originalWording;

    @Enumerated(EnumType.STRING)
    @Column(name = "extraction_status", nullable = false, length = 32)
    private BidConditionStatus extractionStatus;

    @Column(name = "confidence", precision = 5, scale = 4)
    private BigDecimal confidence;

    @Column(name = "interpretation_notes", columnDefinition = "TEXT")
    private String interpretationNotes;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "primary_source_reference_id")
    private SourceReferenceEntity primarySourceReference;

    protected BidDocumentRequirementEntity() {
    }

    public BidDocumentRequirementEntity(
            UUID id,
            TenderEntity tender,
            BidConditionEntity bidCondition,
            String requirementCode,
            String documentName,
            String purpose,
            RequirementLevel requirementLevel,
            BidderApplicability applicableBidderCategory,
            String relatedCriterion,
            String issuingAuthority,
            String submissionStage,
            String clauseNumber,
            String originalWording,
            BidConditionStatus extractionStatus,
            BigDecimal confidence,
            String interpretationNotes,
            SourceReferenceEntity primarySourceReference) {
        this.id = id;
        this.tender = tender;
        this.bidCondition = bidCondition;
        this.requirementCode = requirementCode;
        this.documentName = documentName;
        this.purpose = purpose;
        this.requirementLevel = requirementLevel;
        this.applicableBidderCategory = applicableBidderCategory;
        this.relatedCriterion = relatedCriterion;
        this.issuingAuthority = issuingAuthority;
        this.submissionStage = submissionStage;
        this.clauseNumber = clauseNumber;
        this.originalWording = originalWording;
        this.extractionStatus = extractionStatus;
        this.confidence = confidence;
        this.interpretationNotes = interpretationNotes;
        this.primarySourceReference = primarySourceReference;
    }

    public UUID getId() {
        return id;
    }

    public TenderEntity getTender() {
        return tender;
    }

    public BidConditionEntity getBidCondition() {
        return bidCondition;
    }

    public String getRequirementCode() {
        return requirementCode;
    }

    public String getDocumentName() {
        return documentName;
    }

    public String getPurpose() {
        return purpose;
    }

    public RequirementLevel getRequirementLevel() {
        return requirementLevel;
    }

    public BidderApplicability getApplicableBidderCategory() {
        return applicableBidderCategory;
    }

    public String getRelatedCriterion() {
        return relatedCriterion;
    }

    public String getIssuingAuthority() {
        return issuingAuthority;
    }

    public String getSubmissionStage() {
        return submissionStage;
    }

    public String getClauseNumber() {
        return clauseNumber;
    }

    public String getOriginalWording() {
        return originalWording;
    }

    public BidConditionStatus getExtractionStatus() {
        return extractionStatus;
    }

    public BigDecimal getConfidence() {
        return confidence;
    }

    public String getInterpretationNotes() {
        return interpretationNotes;
    }

    public SourceReferenceEntity getPrimarySourceReference() {
        return primarySourceReference;
    }
}

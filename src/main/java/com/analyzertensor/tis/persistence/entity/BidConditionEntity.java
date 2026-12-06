package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.BidderApplicability;
import com.analyzertensor.tis.common.enums.ComparisonOperator;
import com.analyzertensor.tis.common.enums.LogicalOperator;
import com.analyzertensor.tis.common.enums.RequirementLevel;
import com.analyzertensor.tis.common.enums.SubmissionDateType;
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
 * JPA entity representing a structured bid eligibility, qualification, fee, deadline,
 * or general tender condition, supporting compound AND/OR hierarchies via {@code parentCondition}.
 */
@Entity
@Table(
        name = "bid_conditions",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_bid_condition_code", columnNames = {"tender_id", "condition_code"})
        }
)
public class BidConditionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tender_id", nullable = false, updatable = false)
    private TenderEntity tender;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_condition_id")
    private BidConditionEntity parentCondition;

    @Column(name = "condition_code", nullable = false, length = 64)
    private String conditionCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 48)
    private BidConditionCategory category;

    @Column(name = "sub_type", length = 64)
    private String subType;

    @Column(name = "title", nullable = false, length = 256)
    private String title;

    @Column(name = "original_text", nullable = false, columnDefinition = "TEXT")
    private String originalText;

    @Column(name = "structured_summary", nullable = false, columnDefinition = "TEXT")
    private String structuredSummary;

    @Enumerated(EnumType.STRING)
    @Column(name = "requirement_level", nullable = false, length = 24)
    private RequirementLevel requirementLevel;

    @Enumerated(EnumType.STRING)
    @Column(name = "applicability", nullable = false, length = 32)
    private BidderApplicability applicability;

    @Enumerated(EnumType.STRING)
    @Column(name = "logical_operator", nullable = false, length = 16)
    private LogicalOperator logicalOperator;

    @Column(name = "group_order", nullable = false)
    private int groupOrder;

    @Enumerated(EnumType.STRING)
    @Column(name = "threshold_operator", length = 16)
    private ComparisonOperator thresholdOperator;

    @Column(name = "threshold_wording", columnDefinition = "TEXT")
    private String thresholdWording;

    @Column(name = "amount_numeric", precision = 18, scale = 2)
    private BigDecimal amountNumeric;

    @Column(name = "currency_code", length = 16)
    private String currencyCode;

    @Column(name = "normalized_amount", precision = 18, scale = 2)
    private BigDecimal normalizedAmount;

    @Column(name = "percentage_value", precision = 7, scale = 4)
    private BigDecimal percentageValue;

    @Column(name = "duration_value")
    private Integer durationValue;

    @Column(name = "duration_unit", length = 24)
    private String durationUnit;

    @Column(name = "required_count")
    private Integer requiredCount;

    @Column(name = "financial_year_range", length = 64)
    private String financialYearRange;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_date_type", length = 48)
    private SubmissionDateType eventDateType;

    @Column(name = "event_timestamp_text", length = 128)
    private String eventTimestampText;

    @Column(name = "location_text", length = 256)
    private String locationText;

    @Column(name = "payment_methods", length = 256)
    private String paymentMethods;

    @Column(name = "exceptions_exemptions", columnDefinition = "TEXT")
    private String exceptionsExemptions;

    @Column(name = "clause_number", length = 64)
    private String clauseNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "extraction_status", nullable = false, length = 32)
    private BidConditionStatus extractionStatus;

    @Column(name = "confidence", precision = 5, scale = 4)
    private BigDecimal confidence;

    @Column(name = "evidence_text", columnDefinition = "TEXT")
    private String evidenceText;

    @Column(name = "interpretation_notes", columnDefinition = "TEXT")
    private String interpretationNotes;

    @Column(name = "effective_value_id")
    private UUID effectiveValueId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "primary_source_reference_id")
    private SourceReferenceEntity primarySourceReference;

    protected BidConditionEntity() {
    }

    public BidConditionEntity(
            UUID id,
            TenderEntity tender,
            BidConditionEntity parentCondition,
            String conditionCode,
            BidConditionCategory category,
            String subType,
            String title,
            String originalText,
            String structuredSummary,
            RequirementLevel requirementLevel,
            BidderApplicability applicability,
            LogicalOperator logicalOperator,
            int groupOrder,
            ComparisonOperator thresholdOperator,
            String thresholdWording,
            BigDecimal amountNumeric,
            String currencyCode,
            BigDecimal normalizedAmount,
            BigDecimal percentageValue,
            Integer durationValue,
            String durationUnit,
            Integer requiredCount,
            String financialYearRange,
            SubmissionDateType eventDateType,
            String eventTimestampText,
            String locationText,
            String paymentMethods,
            String exceptionsExemptions,
            String clauseNumber,
            BidConditionStatus extractionStatus,
            BigDecimal confidence,
            String evidenceText,
            String interpretationNotes,
            UUID effectiveValueId,
            SourceReferenceEntity primarySourceReference) {
        this.id = id;
        this.tender = tender;
        this.parentCondition = parentCondition;
        this.conditionCode = conditionCode;
        this.category = category;
        this.subType = subType;
        this.title = title;
        this.originalText = originalText;
        this.structuredSummary = structuredSummary;
        this.requirementLevel = requirementLevel;
        this.applicability = applicability;
        this.logicalOperator = logicalOperator;
        this.groupOrder = groupOrder;
        this.thresholdOperator = thresholdOperator;
        this.thresholdWording = thresholdWording;
        this.amountNumeric = amountNumeric;
        this.currencyCode = currencyCode;
        this.normalizedAmount = normalizedAmount;
        this.percentageValue = percentageValue;
        this.durationValue = durationValue;
        this.durationUnit = durationUnit;
        this.requiredCount = requiredCount;
        this.financialYearRange = financialYearRange;
        this.eventDateType = eventDateType;
        this.eventTimestampText = eventTimestampText;
        this.locationText = locationText;
        this.paymentMethods = paymentMethods;
        this.exceptionsExemptions = exceptionsExemptions;
        this.clauseNumber = clauseNumber;
        this.extractionStatus = extractionStatus;
        this.confidence = confidence;
        this.evidenceText = evidenceText;
        this.interpretationNotes = interpretationNotes;
        this.effectiveValueId = effectiveValueId;
        this.primarySourceReference = primarySourceReference;
    }

    public UUID getId() {
        return id;
    }

    public TenderEntity getTender() {
        return tender;
    }

    public BidConditionEntity getParentCondition() {
        return parentCondition;
    }

    public String getConditionCode() {
        return conditionCode;
    }

    public BidConditionCategory getCategory() {
        return category;
    }

    public String getSubType() {
        return subType;
    }

    public String getTitle() {
        return title;
    }

    public String getOriginalText() {
        return originalText;
    }

    public String getStructuredSummary() {
        return structuredSummary;
    }

    public RequirementLevel getRequirementLevel() {
        return requirementLevel;
    }

    public BidderApplicability getApplicability() {
        return applicability;
    }

    public LogicalOperator getLogicalOperator() {
        return logicalOperator;
    }

    public int getGroupOrder() {
        return groupOrder;
    }

    public ComparisonOperator getThresholdOperator() {
        return thresholdOperator;
    }

    public String getThresholdWording() {
        return thresholdWording;
    }

    public BigDecimal getAmountNumeric() {
        return amountNumeric;
    }

    public String getCurrencyCode() {
        return currencyCode;
    }

    public BigDecimal getNormalizedAmount() {
        return normalizedAmount;
    }

    public BigDecimal getPercentageValue() {
        return percentageValue;
    }

    public Integer getDurationValue() {
        return durationValue;
    }

    public String getDurationUnit() {
        return durationUnit;
    }

    public Integer getRequiredCount() {
        return requiredCount;
    }

    public String getFinancialYearRange() {
        return financialYearRange;
    }

    public SubmissionDateType getEventDateType() {
        return eventDateType;
    }

    public String getEventTimestampText() {
        return eventTimestampText;
    }

    public String getLocationText() {
        return locationText;
    }

    public String getPaymentMethods() {
        return paymentMethods;
    }

    public String getExceptionsExemptions() {
        return exceptionsExemptions;
    }

    public String getClauseNumber() {
        return clauseNumber;
    }

    public BidConditionStatus getExtractionStatus() {
        return extractionStatus;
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

    public UUID getEffectiveValueId() {
        return effectiveValueId;
    }

    public SourceReferenceEntity getPrimarySourceReference() {
        return primarySourceReference;
    }

    public void setEffectiveValueId(UUID effectiveValueId) {
        this.effectiveValueId = effectiveValueId;
    }

    public void setExtractionStatus(BidConditionStatus extractionStatus) {
        this.extractionStatus = extractionStatus;
    }

    public void setInterpretationNotes(String interpretationNotes) {
        this.interpretationNotes = interpretationNotes;
    }

    public void setEventTimestampText(String eventTimestampText) {
        this.eventTimestampText = eventTimestampText;
    }

    public void setAmountNumeric(BigDecimal amountNumeric) {
        this.amountNumeric = amountNumeric;
    }

    public void setNormalizedAmount(BigDecimal normalizedAmount) {
        this.normalizedAmount = normalizedAmount;
    }

    public void setCurrencyCode(String currencyCode) {
        this.currencyCode = currencyCode;
    }
}

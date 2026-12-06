package com.analyzertensor.tis.extraction.bid;

import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.BidderApplicability;
import com.analyzertensor.tis.common.enums.ComparisonOperator;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.LogicalOperator;
import com.analyzertensor.tis.common.enums.RequirementLevel;
import com.analyzertensor.tis.common.enums.SubmissionDateType;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Shared internal domain drafts used across the Phase 6 bid condition extraction pipeline.
 */
public final class BidExtractionModels {

    private BidExtractionModels() {
    }

    public record ClauseContext(
            UUID documentId,
            String documentName,
            DocumentRole documentRole,
            Short precedenceRank,
            UUID corrigendumId,
            String sectionHeading,
            String clauseNumber,
            SourceReferenceEntity sourceReference,
            BigDecimal baseConfidence,
            boolean tableRow) {
    }

    public record ExtractedConditionValueDraft(
            String rawValue,
            String normalizedValue,
            BigDecimal normalizedNumeric,
            String unitOriginal,
            String unitNormalized,
            ExtractionValueStatus extractionStatus,
            Short precedenceRank,
            UUID corrigendumId,
            BigDecimal confidence,
            SourceReferenceEntity sourceReference,
            String evidenceText,
            String interpretationNotes) {
    }

    public record BidConditionCandidate(
            String logicalKey,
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
            SourceReferenceEntity primarySourceReference,
            ExtractedConditionValueDraft valueDraft,
            List<BidConditionCandidate> children) {

        public BidConditionCandidate withStatusAndNotes(BidConditionStatus newStatus, String extraNote) {
            String mergedNotes = (interpretationNotes == null || interpretationNotes.isBlank())
                    ? extraNote
                    : (extraNote == null || extraNote.isBlank() ? interpretationNotes : interpretationNotes + " | " + extraNote);
            return new BidConditionCandidate(
                    logicalKey, category, subType, title, originalText, structuredSummary,
                    requirementLevel, applicability, logicalOperator, groupOrder,
                    thresholdOperator, thresholdWording, amountNumeric, currencyCode, normalizedAmount,
                    percentageValue, durationValue, durationUnit, requiredCount, financialYearRange,
                    eventDateType, eventTimestampText, locationText, paymentMethods, exceptionsExemptions,
                    clauseNumber, newStatus, confidence, evidenceText, mergedNotes,
                    primarySourceReference, valueDraft, children
            );
        }
    }

    public record DocumentRequirementCandidate(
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
    }

    public record PendingBidWarning(
            WarningSeverity severity,
            WarningType warningType,
            UUID targetId,
            String message,
            String detailsJson,
            SourceReferenceEntity primarySourceReference,
            SourceReferenceEntity secondarySourceReference) {
    }
}

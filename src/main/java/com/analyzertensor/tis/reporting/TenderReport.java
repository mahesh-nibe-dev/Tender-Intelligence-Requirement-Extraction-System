package com.analyzertensor.tis.reporting;

import com.analyzertensor.tis.common.enums.AmendmentAction;
import com.analyzertensor.tis.common.enums.AmendmentAssociationStatus;
import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.BidderApplicability;
import com.analyzertensor.tis.common.enums.ComparisonOperator;
import com.analyzertensor.tis.common.enums.CorrigendumType;
import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.LogicalOperator;
import com.analyzertensor.tis.common.enums.ParameterGroup;
import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.common.enums.ReportStatus;
import com.analyzertensor.tis.common.enums.RequirementLevel;
import com.analyzertensor.tis.common.enums.ResolutionDecisionStatus;
import com.analyzertensor.tis.common.enums.ResolutionRule;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.common.enums.SubmissionDateType;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pure domain model for a consolidated, read-only tender intelligence report,
 * decoupled from REST/Jackson presentation DTOs to keep module dependencies acyclic.
 */
public record TenderReport(
        String schemaVersion,
        ReportStatus reportStatus,
        Instant generatedAt,
        TenderOverview tenderOverview,
        List<DocumentInventoryItem> documentInventory,
        List<ReportPump> pumpRequirements,
        ReportBidConditionsSection bidConditions,
        CorrigendumHistory corrigendumHistory,
        List<ReportWarning> validationWarnings,
        ExtractionSummary extractionSummary
) {

    public record TenderOverview(
            UUID tenderId,
            String tenderReferenceNumber,
            String title,
            String issuingAuthority,
            TenderStatus tenderStatus,
            String processingStage,
            List<String> publicationDates,
            String submissionDeadline,
            String technicalBidOpeningDate,
            String financialBidOpeningDate,
            String preBidMeetingDate,
            String clarificationDeadline,
            Instant createdAt,
            Instant updatedAt,
            Instant completedAt
    ) {
    }

    public record DocumentInventoryItem(
            UUID documentId,
            String originalFilename,
            String fileExtension,
            String contentType,
            long fileSizeBytes,
            DocumentRole documentRole,
            Short precedenceRank,
            Integer corrigendumSequence,
            IngestionStatus ingestionStatus,
            DocumentProcessingStatus processingStatus,
            String extractionStatus,
            Integer pageCount,
            Integer sheetCount,
            int extractedSegmentCount,
            boolean ocrUsed,
            String processingError,
            String failureReason,
            List<ReportWarning> relevantWarnings,
            Instant uploadedAt,
            Instant processedAt
    ) {
    }

    public record ReportSourceCoordinates(
            UUID sourceReferenceId,
            SourceType sourceType,
            Integer pageNumber,
            String sheetName,
            String sectionName,
            Integer tableIndex,
            Integer rowIndex,
            Integer columnIndex,
            String cellCoordinate,
            BigDecimal extractionConfidence,
            String rawExcerpt
    ) {
    }

    public record ReportSourceSummary(
            UUID documentId,
            String documentName,
            ReportSourceCoordinates sourceReference
    ) {
    }

    public record ReportValue(
            UUID valueId,
            String rawValue,
            String normalizedValue,
            BigDecimal normalizedNumeric,
            String unitOriginal,
            String unitNormalized,
            ExtractionValueStatus extractionStatus,
            ResolutionState resolutionState,
            Short precedenceRank,
            UUID corrigendumId,
            UUID supersedesValueId,
            BigDecimal confidence,
            String evidenceText,
            String interpretationNotes,
            UUID documentId,
            String documentName,
            ReportSourceCoordinates sourceReference
    ) {
    }

    public record ReportPump(
            UUID pumpId,
            String pumpCode,
            String pumpName,
            String pumpTag,
            PumpCategory pumpCategory,
            String configuration,
            boolean active,
            String resolutionStatus,
            BigDecimal classificationConfidence,
            String classificationEvidence,
            ReportQuantity quantity,
            List<ReportPumpParameter> parameters,
            List<String> specialRequirements,
            ReportSourceSummary primarySource
    ) {
    }

    public record ReportQuantity(
            Integer total,
            Integer working,
            Integer standby,
            ExtractionValueStatus status,
            String resolutionStatus,
            String sourceWording,
            ReportValue effectiveValue,
            List<ReportValue> conflictingValues,
            List<ReportValue> historicalValues
    ) {
    }

    public record ReportPumpParameter(
            UUID parameterId,
            ParameterGroup parameterGroup,
            String parameterName,
            String displayLabel,
            ExtractionValueStatus extractionStatus,
            ResolutionState resolutionState,
            boolean withdrawn,
            ReportValue effectiveValue,
            List<ReportValue> conflictingValues,
            List<ReportValue> historicalValues,
            ReportSourceSummary primarySource
    ) {
    }

    public record ReportBidConditionsSection(
            int totalConditions,
            Map<BidConditionCategory, List<ReportBidCondition>> conditionsByCategory,
            List<ReportDocumentRequirement> documentRequirements
    ) {
    }

    public record ReportBidCondition(
            UUID conditionId,
            String conditionCode,
            UUID parentConditionId,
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
            boolean withdrawn,
            BigDecimal confidence,
            String interpretationNotes,
            ReportValue effectiveValue,
            List<ReportValue> conflictingValues,
            List<ReportValue> historicalValues,
            List<ReportBidCondition> childConditions,
            ReportSourceSummary sourceReference
    ) {
    }

    public record ReportDocumentRequirement(
            UUID requirementId,
            String requirementCode,
            UUID bidConditionId,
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
            ReportSourceSummary sourceReference
    ) {
    }

    public record ReportCorrigendum(
            UUID id,
            UUID documentId,
            String originalFilename,
            CorrigendumType corrigendumType,
            String corrigendumNumber,
            LocalDate issueDate,
            int sequenceOrder,
            String title,
            BigDecimal classificationConfidence,
            String classificationEvidence,
            ReportSourceCoordinates sourceReference
    ) {
    }

    public record ReportAmendment(
            UUID id,
            UUID corrigendumId,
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
            UUID generatedValueId,
            ReportSourceCoordinates sourceReference
    ) {
    }

    public record ReportResolutionDecision(
            UUID id,
            ExtractedValueTargetType targetType,
            UUID targetId,
            String logicalRequirementLabel,
            ResolutionDecisionStatus resolutionStatus,
            ResolutionRule ruleApplied,
            UUID selectedEffectiveValueId,
            UUID previousEffectiveValueId,
            List<UUID> candidateValueIds,
            String precedenceComparison,
            String amendmentRelationship,
            String explanation,
            String ambiguityNotes,
            Instant resolvedAt
    ) {
    }

    public record CorrigendumHistory(
            List<ReportCorrigendum> corrigenda,
            List<ReportAmendment> amendments,
            List<ReportResolutionDecision> resolutionDecisions,
            List<ReportResolutionDecision> unresolvedConflicts
    ) {
    }

    public record ReportWarning(
            UUID warningId,
            WarningSeverity severity,
            WarningType warningType,
            ExtractedValueTargetType targetType,
            UUID targetId,
            String message,
            String resolutionStatus,
            ReportSourceSummary primarySource,
            ReportSourceSummary secondarySource
    ) {
    }

    public record ExtractionSummary(
            int totalUploadedDocuments,
            int processedDocuments,
            int pendingDocuments,
            int failedDocuments,
            int identifiedPumps,
            int activePumps,
            int withdrawnPumps,
            int extractedPumpParameters,
            int extractedBidConditions,
            int requiredDocumentsCount,
            int corrigendaIdentified,
            int amendmentsParsed,
            int resolutionDecisionsCount,
            int unresolvedConflicts,
            int validationWarnings,
            int criticalWarnings
    ) {
    }
}

package com.analyzertensor.tis.api.report;

import com.analyzertensor.tis.api.tender.ExtractedContentDto.SourceReferenceDto;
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
import com.analyzertensor.tis.common.enums.SubmissionDateType;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.reporting.TenderReport;
import com.analyzertensor.tis.reporting.TenderReport.CorrigendumHistory;
import com.analyzertensor.tis.reporting.TenderReport.DocumentInventoryItem;
import com.analyzertensor.tis.reporting.TenderReport.ExtractionSummary;
import com.analyzertensor.tis.reporting.TenderReport.ReportAmendment;
import com.analyzertensor.tis.reporting.TenderReport.ReportBidCondition;
import com.analyzertensor.tis.reporting.TenderReport.ReportBidConditionsSection;
import com.analyzertensor.tis.reporting.TenderReport.ReportCorrigendum;
import com.analyzertensor.tis.reporting.TenderReport.ReportDocumentRequirement;
import com.analyzertensor.tis.reporting.TenderReport.ReportPump;
import com.analyzertensor.tis.reporting.TenderReport.ReportPumpParameter;
import com.analyzertensor.tis.reporting.TenderReport.ReportQuantity;
import com.analyzertensor.tis.reporting.TenderReport.ReportResolutionDecision;
import com.analyzertensor.tis.reporting.TenderReport.ReportSourceCoordinates;
import com.analyzertensor.tis.reporting.TenderReport.ReportSourceSummary;
import com.analyzertensor.tis.reporting.TenderReport.ReportValue;
import com.analyzertensor.tis.reporting.TenderReport.ReportWarning;
import com.analyzertensor.tis.reporting.TenderReport.TenderOverview;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Consolidated REST JSON response DTO mapped strictly from {@link TenderReport}
 * without exposing JPA entities or internal filesystem storage keys.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TenderReportResponse(
        @JsonProperty("schema_version") String schemaVersion,
        @JsonProperty("report_status") ReportStatus reportStatus,
        @JsonProperty("generated_at") Instant generatedAt,
        @JsonProperty("tender_overview") TenderOverviewDto tenderOverview,
        @JsonProperty("document_inventory") List<DocumentInventoryItemDto> documentInventory,
        @JsonProperty("pump_requirements") List<ReportPumpDto> pumpRequirements,
        @JsonProperty("bid_conditions") ReportBidConditionsSectionDto bidConditions,
        @JsonProperty("corrigendum_history") CorrigendumHistoryDto corrigendumHistory,
        @JsonProperty("validation_warnings") List<ReportWarningDto> validationWarnings,
        @JsonProperty("extraction_summary") ExtractionSummaryDto extractionSummary
) {

    public static TenderReportResponse from(TenderReport report) {
        return new TenderReportResponse(
                report.schemaVersion(),
                report.reportStatus(),
                report.generatedAt(),
                TenderOverviewDto.from(report.tenderOverview()),
                report.documentInventory().stream().map(DocumentInventoryItemDto::from).toList(),
                report.pumpRequirements().stream().map(ReportPumpDto::from).toList(),
                ReportBidConditionsSectionDto.from(report.bidConditions()),
                CorrigendumHistoryDto.from(report.corrigendumHistory()),
                report.validationWarnings().stream().map(ReportWarningDto::from).toList(),
                ExtractionSummaryDto.from(report.extractionSummary())
        );
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TenderOverviewDto(
            @JsonProperty("tender_id") UUID tenderId,
            @JsonProperty("tender_reference_number") String tenderReferenceNumber,
            @JsonProperty("title") String title,
            @JsonProperty("issuing_authority") String issuingAuthority,
            @JsonProperty("tender_status") TenderStatus tenderStatus,
            @JsonProperty("processing_stage") String processingStage,
            @JsonProperty("publication_dates") List<String> publicationDates,
            @JsonProperty("submission_deadline") String submissionDeadline,
            @JsonProperty("technical_bid_opening_date") String technicalBidOpeningDate,
            @JsonProperty("financial_bid_opening_date") String financialBidOpeningDate,
            @JsonProperty("pre_bid_meeting_date") String preBidMeetingDate,
            @JsonProperty("clarification_deadline") String clarificationDeadline,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt,
            @JsonProperty("completed_at") Instant completedAt
    ) {
        static TenderOverviewDto from(TenderOverview o) {
            return new TenderOverviewDto(
                    o.tenderId(), o.tenderReferenceNumber(), o.title(), o.issuingAuthority(),
                    o.tenderStatus(), o.processingStage(), o.publicationDates(), o.submissionDeadline(),
                    o.technicalBidOpeningDate(), o.financialBidOpeningDate(), o.preBidMeetingDate(),
                    o.clarificationDeadline(), o.createdAt(), o.updatedAt(), o.completedAt());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DocumentInventoryItemDto(
            @JsonProperty("document_id") UUID documentId,
            @JsonProperty("original_filename") String originalFilename,
            @JsonProperty("file_extension") String fileExtension,
            @JsonProperty("content_type") String contentType,
            @JsonProperty("file_size_bytes") long fileSizeBytes,
            @JsonProperty("document_role") DocumentRole documentRole,
            @JsonProperty("precedence_rank") Short precedenceRank,
            @JsonProperty("corrigendum_sequence") Integer corrigendumSequence,
            @JsonProperty("ingestion_status") IngestionStatus ingestionStatus,
            @JsonProperty("processing_status") DocumentProcessingStatus processingStatus,
            @JsonProperty("extraction_status") String extractionStatus,
            @JsonProperty("page_count") Integer pageCount,
            @JsonProperty("sheet_count") Integer sheetCount,
            @JsonProperty("extracted_segment_count") int extractedSegmentCount,
            @JsonProperty("ocr_used") boolean ocrUsed,
            @JsonProperty("processing_error") String processingError,
            @JsonProperty("failure_reason") String failureReason,
            @JsonProperty("relevant_warnings") List<ReportWarningDto> relevantWarnings,
            @JsonProperty("uploaded_at") Instant uploadedAt,
            @JsonProperty("processed_at") Instant processedAt
    ) {
        static DocumentInventoryItemDto from(DocumentInventoryItem i) {
            return new DocumentInventoryItemDto(
                    i.documentId(), i.originalFilename(), i.fileExtension(), i.contentType(),
                    i.fileSizeBytes(), i.documentRole(), i.precedenceRank(), i.corrigendumSequence(),
                    i.ingestionStatus(), i.processingStatus(), i.extractionStatus(), i.pageCount(),
                    i.sheetCount(), i.extractedSegmentCount(), i.ocrUsed(), i.processingError(),
                    i.failureReason(), i.relevantWarnings().stream().map(ReportWarningDto::from).toList(),
                    i.uploadedAt(), i.processedAt());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportValueDto(
            @JsonProperty("value_id") UUID valueId,
            @JsonProperty("raw_value") String rawValue,
            @JsonProperty("normalized_value") String normalizedValue,
            @JsonProperty("normalized_numeric") BigDecimal normalizedNumeric,
            @JsonProperty("unit_original") String unitOriginal,
            @JsonProperty("unit_normalized") String unitNormalized,
            @JsonProperty("extraction_status") ExtractionValueStatus extractionStatus,
            @JsonProperty("resolution_state") ResolutionState resolutionState,
            @JsonProperty("precedence_rank") Short precedenceRank,
            @JsonProperty("corrigendum_id") UUID corrigendumId,
            @JsonProperty("supersedes_value_id") UUID supersedesValueId,
            @JsonProperty("confidence") BigDecimal confidence,
            @JsonProperty("evidence_text") String evidenceText,
            @JsonProperty("interpretation_notes") String interpretationNotes,
            @JsonProperty("document_id") UUID documentId,
            @JsonProperty("document_name") String documentName,
            @JsonProperty("source_reference") SourceReferenceDto sourceReference
    ) {
        static ReportValueDto from(ReportValue v) {
            return v == null ? null : new ReportValueDto(
                    v.valueId(), v.rawValue(), v.normalizedValue(), v.normalizedNumeric(),
                    v.unitOriginal(), v.unitNormalized(), v.extractionStatus(), v.resolutionState(),
                    v.precedenceRank(), v.corrigendumId(), v.supersedesValueId(), v.confidence(),
                    v.evidenceText(), v.interpretationNotes(), v.documentId(), v.documentName(),
                    toSourceRefDto(v.sourceReference()));
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportPumpDto(
            @JsonProperty("pump_id") UUID pumpId,
            @JsonProperty("pump_code") String pumpCode,
            @JsonProperty("pump_name") String pumpName,
            @JsonProperty("pump_tag") String pumpTag,
            @JsonProperty("pump_category") PumpCategory pumpCategory,
            @JsonProperty("configuration") String configuration,
            @JsonProperty("active") boolean active,
            @JsonProperty("resolution_status") String resolutionStatus,
            @JsonProperty("classification_confidence") BigDecimal classificationConfidence,
            @JsonProperty("classification_evidence") String classificationEvidence,
            @JsonProperty("quantity") ReportQuantityDto quantity,
            @JsonProperty("parameters") List<ReportPumpParameterDto> parameters,
            @JsonProperty("special_requirements") List<String> specialRequirements,
            @JsonProperty("primary_source") ReportSourceSummaryDto primarySource
    ) {
        static ReportPumpDto from(ReportPump p) {
            return new ReportPumpDto(
                    p.pumpId(), p.pumpCode(), p.pumpName(), p.pumpTag(), p.pumpCategory(),
                    p.configuration(), p.active(), p.resolutionStatus(), p.classificationConfidence(),
                    p.classificationEvidence(), ReportQuantityDto.from(p.quantity()),
                    p.parameters().stream().map(ReportPumpParameterDto::from).toList(),
                    p.specialRequirements(), ReportSourceSummaryDto.from(p.primarySource()));
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportQuantityDto(
            @JsonProperty("total") Integer total,
            @JsonProperty("working") Integer working,
            @JsonProperty("standby") Integer standby,
            @JsonProperty("status") ExtractionValueStatus status,
            @JsonProperty("resolution_status") String resolutionStatus,
            @JsonProperty("source_wording") String sourceWording,
            @JsonProperty("effective_value") ReportValueDto effectiveValue,
            @JsonProperty("conflicting_values") List<ReportValueDto> conflictingValues,
            @JsonProperty("historical_values") List<ReportValueDto> historicalValues
    ) {
        static ReportQuantityDto from(ReportQuantity q) {
            return new ReportQuantityDto(
                    q.total(), q.working(), q.standby(), q.status(), q.resolutionStatus(), q.sourceWording(),
                    ReportValueDto.from(q.effectiveValue()),
                    q.conflictingValues().stream().map(ReportValueDto::from).toList(),
                    q.historicalValues().stream().map(ReportValueDto::from).toList());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportPumpParameterDto(
            @JsonProperty("parameter_id") UUID parameterId,
            @JsonProperty("parameter_group") ParameterGroup parameterGroup,
            @JsonProperty("parameter_name") String parameterName,
            @JsonProperty("display_label") String displayLabel,
            @JsonProperty("extraction_status") ExtractionValueStatus extractionStatus,
            @JsonProperty("resolution_state") ResolutionState resolutionState,
            @JsonProperty("withdrawn") boolean withdrawn,
            @JsonProperty("effective_value") ReportValueDto effectiveValue,
            @JsonProperty("conflicting_values") List<ReportValueDto> conflictingValues,
            @JsonProperty("historical_values") List<ReportValueDto> historicalValues,
            @JsonProperty("primary_source") ReportSourceSummaryDto primarySource
    ) {
        static ReportPumpParameterDto from(ReportPumpParameter pp) {
            return new ReportPumpParameterDto(
                    pp.parameterId(), pp.parameterGroup(), pp.parameterName(), pp.displayLabel(),
                    pp.extractionStatus(), pp.resolutionState(), pp.withdrawn(),
                    ReportValueDto.from(pp.effectiveValue()),
                    pp.conflictingValues().stream().map(ReportValueDto::from).toList(),
                    pp.historicalValues().stream().map(ReportValueDto::from).toList(),
                    ReportSourceSummaryDto.from(pp.primarySource()));
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportBidConditionsSectionDto(
            @JsonProperty("total_conditions") int totalConditions,
            @JsonProperty("conditions_by_category") Map<BidConditionCategory, List<ReportBidConditionDto>> conditionsByCategory,
            @JsonProperty("document_requirements") List<ReportDocumentRequirementDto> documentRequirements
    ) {
        static ReportBidConditionsSectionDto from(ReportBidConditionsSection sec) {
            Map<BidConditionCategory, List<ReportBidConditionDto>> mapped = new EnumMap<>(BidConditionCategory.class);
            sec.conditionsByCategory().forEach((k, v) ->
                    mapped.put(k, v.stream().map(ReportBidConditionDto::from).toList()));
            return new ReportBidConditionsSectionDto(
                    sec.totalConditions(),
                    mapped,
                    sec.documentRequirements().stream().map(ReportDocumentRequirementDto::from).toList());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportBidConditionDto(
            @JsonProperty("condition_id") UUID conditionId,
            @JsonProperty("condition_code") String conditionCode,
            @JsonProperty("parent_condition_id") UUID parentConditionId,
            @JsonProperty("category") BidConditionCategory category,
            @JsonProperty("sub_type") String subType,
            @JsonProperty("title") String title,
            @JsonProperty("original_text") String originalText,
            @JsonProperty("structured_summary") String structuredSummary,
            @JsonProperty("requirement_level") RequirementLevel requirementLevel,
            @JsonProperty("applicability") BidderApplicability applicability,
            @JsonProperty("logical_operator") LogicalOperator logicalOperator,
            @JsonProperty("group_order") int groupOrder,
            @JsonProperty("threshold_operator") ComparisonOperator thresholdOperator,
            @JsonProperty("threshold_wording") String thresholdWording,
            @JsonProperty("amount_numeric") BigDecimal amountNumeric,
            @JsonProperty("currency_code") String currencyCode,
            @JsonProperty("normalized_amount") BigDecimal normalizedAmount,
            @JsonProperty("percentage_value") BigDecimal percentageValue,
            @JsonProperty("duration_value") Integer durationValue,
            @JsonProperty("duration_unit") String durationUnit,
            @JsonProperty("required_count") Integer requiredCount,
            @JsonProperty("financial_year_range") String financialYearRange,
            @JsonProperty("event_date_type") SubmissionDateType eventDateType,
            @JsonProperty("event_timestamp_text") String eventTimestampText,
            @JsonProperty("location_text") String locationText,
            @JsonProperty("payment_methods") String paymentMethods,
            @JsonProperty("exceptions_exemptions") String exceptionsExemptions,
            @JsonProperty("clause_number") String clauseNumber,
            @JsonProperty("extraction_status") BidConditionStatus extractionStatus,
            @JsonProperty("withdrawn") boolean withdrawn,
            @JsonProperty("confidence") BigDecimal confidence,
            @JsonProperty("interpretation_notes") String interpretationNotes,
            @JsonProperty("effective_value") ReportValueDto effectiveValue,
            @JsonProperty("conflicting_values") List<ReportValueDto> conflictingValues,
            @JsonProperty("historical_values") List<ReportValueDto> historicalValues,
            @JsonProperty("child_conditions") List<ReportBidConditionDto> childConditions,
            @JsonProperty("source_reference") ReportSourceSummaryDto sourceReference
    ) {
        static ReportBidConditionDto from(ReportBidCondition c) {
            return new ReportBidConditionDto(
                    c.conditionId(), c.conditionCode(), c.parentConditionId(), c.category(), c.subType(),
                    c.title(), c.originalText(), c.structuredSummary(), c.requirementLevel(),
                    c.applicability(), c.logicalOperator(), c.groupOrder(), c.thresholdOperator(),
                    c.thresholdWording(), c.amountNumeric(), c.currencyCode(), c.normalizedAmount(),
                    c.percentageValue(), c.durationValue(), c.durationUnit(), c.requiredCount(),
                    c.financialYearRange(), c.eventDateType(), c.eventTimestampText(), c.locationText(),
                    c.paymentMethods(), c.exceptionsExemptions(), c.clauseNumber(), c.extractionStatus(),
                    c.withdrawn(), c.confidence(), c.interpretationNotes(), ReportValueDto.from(c.effectiveValue()),
                    c.conflictingValues().stream().map(ReportValueDto::from).toList(),
                    c.historicalValues().stream().map(ReportValueDto::from).toList(),
                    c.childConditions() == null ? null : c.childConditions().stream().map(ReportBidConditionDto::from).toList(),
                    ReportSourceSummaryDto.from(c.sourceReference()));
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportDocumentRequirementDto(
            @JsonProperty("requirement_id") UUID requirementId,
            @JsonProperty("requirement_code") String requirementCode,
            @JsonProperty("bid_condition_id") UUID bidConditionId,
            @JsonProperty("document_name") String documentName,
            @JsonProperty("purpose") String purpose,
            @JsonProperty("requirement_level") RequirementLevel requirementLevel,
            @JsonProperty("applicable_bidder_category") BidderApplicability applicableBidderCategory,
            @JsonProperty("related_criterion") String relatedCriterion,
            @JsonProperty("issuing_authority") String issuingAuthority,
            @JsonProperty("submission_stage") String submissionStage,
            @JsonProperty("clause_number") String clauseNumber,
            @JsonProperty("original_wording") String originalWording,
            @JsonProperty("extraction_status") BidConditionStatus extractionStatus,
            @JsonProperty("confidence") BigDecimal confidence,
            @JsonProperty("interpretation_notes") String interpretationNotes,
            @JsonProperty("source_reference") ReportSourceSummaryDto sourceReference
    ) {
        static ReportDocumentRequirementDto from(ReportDocumentRequirement r) {
            return new ReportDocumentRequirementDto(
                    r.requirementId(), r.requirementCode(), r.bidConditionId(), r.documentName(), r.purpose(),
                    r.requirementLevel(), r.applicableBidderCategory(), r.relatedCriterion(), r.issuingAuthority(),
                    r.submissionStage(), r.clauseNumber(), r.originalWording(), r.extractionStatus(),
                    r.confidence(), r.interpretationNotes(), ReportSourceSummaryDto.from(r.sourceReference()));
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportCorrigendumDto(
            @JsonProperty("id") UUID id,
            @JsonProperty("document_id") UUID documentId,
            @JsonProperty("original_filename") String originalFilename,
            @JsonProperty("corrigendum_type") CorrigendumType corrigendumType,
            @JsonProperty("corrigendum_number") String corrigendumNumber,
            @JsonProperty("issue_date") LocalDate issueDate,
            @JsonProperty("sequence_order") int sequenceOrder,
            @JsonProperty("title") String title,
            @JsonProperty("classification_confidence") BigDecimal classificationConfidence,
            @JsonProperty("classification_evidence") String classificationEvidence,
            @JsonProperty("source_reference") SourceReferenceDto sourceReference
    ) {
        static ReportCorrigendumDto from(ReportCorrigendum c) {
            return new ReportCorrigendumDto(
                    c.id(), c.documentId(), c.originalFilename(), c.corrigendumType(), c.corrigendumNumber(),
                    c.issueDate(), c.sequenceOrder(), c.title(), c.classificationConfidence(),
                    c.classificationEvidence(), toSourceRefDto(c.sourceReference()));
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportAmendmentDto(
            @JsonProperty("id") UUID id,
            @JsonProperty("corrigendum_id") UUID corrigendumId,
            @JsonProperty("amendment_action") AmendmentAction amendmentAction,
            @JsonProperty("target_type") ExtractedValueTargetType targetType,
            @JsonProperty("target_id") UUID targetId,
            @JsonProperty("target_pump_tag") String targetPumpTag,
            @JsonProperty("target_pump_name") String targetPumpName,
            @JsonProperty("target_parameter_name") String targetParameterName,
            @JsonProperty("target_clause_reference") String targetClauseReference,
            @JsonProperty("original_text_excerpt") String originalTextExcerpt,
            @JsonProperty("revised_raw_value") String revisedRawValue,
            @JsonProperty("revised_normalized_value") String revisedNormalizedValue,
            @JsonProperty("revised_unit") String revisedUnit,
            @JsonProperty("clarification_notes") String clarificationNotes,
            @JsonProperty("association_status") AmendmentAssociationStatus associationStatus,
            @JsonProperty("association_confidence") BigDecimal associationConfidence,
            @JsonProperty("association_evidence") String associationEvidence,
            @JsonProperty("generated_value_id") UUID generatedValueId,
            @JsonProperty("source_reference") SourceReferenceDto sourceReference
    ) {
        static ReportAmendmentDto from(ReportAmendment a) {
            return new ReportAmendmentDto(
                    a.id(), a.corrigendumId(), a.amendmentAction(), a.targetType(), a.targetId(),
                    a.targetPumpTag(), a.targetPumpName(), a.targetParameterName(), a.targetClauseReference(),
                    a.originalTextExcerpt(), a.revisedRawValue(), a.revisedNormalizedValue(), a.revisedUnit(),
                    a.clarificationNotes(), a.associationStatus(), a.associationConfidence(),
                    a.associationEvidence(), a.generatedValueId(), toSourceRefDto(a.sourceReference()));
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportResolutionDecisionDto(
            @JsonProperty("id") UUID id,
            @JsonProperty("target_type") ExtractedValueTargetType targetType,
            @JsonProperty("target_id") UUID targetId,
            @JsonProperty("logical_requirement_label") String logicalRequirementLabel,
            @JsonProperty("resolution_status") ResolutionDecisionStatus resolutionStatus,
            @JsonProperty("rule_applied") ResolutionRule ruleApplied,
            @JsonProperty("selected_effective_value_id") UUID selectedEffectiveValueId,
            @JsonProperty("previous_effective_value_id") UUID previousEffectiveValueId,
            @JsonProperty("candidate_value_ids") List<UUID> candidateValueIds,
            @JsonProperty("precedence_comparison") String precedenceComparison,
            @JsonProperty("amendment_relationship") String amendmentRelationship,
            @JsonProperty("explanation") String explanation,
            @JsonProperty("ambiguity_notes") String ambiguityNotes,
            @JsonProperty("resolved_at") Instant resolvedAt
    ) {
        static ReportResolutionDecisionDto from(ReportResolutionDecision d) {
            return new ReportResolutionDecisionDto(
                    d.id(), d.targetType(), d.targetId(), d.logicalRequirementLabel(), d.resolutionStatus(),
                    d.ruleApplied(), d.selectedEffectiveValueId(), d.previousEffectiveValueId(),
                    d.candidateValueIds(), d.precedenceComparison(), d.amendmentRelationship(),
                    d.explanation(), d.ambiguityNotes(), d.resolvedAt());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CorrigendumHistoryDto(
            @JsonProperty("corrigenda") List<ReportCorrigendumDto> corrigenda,
            @JsonProperty("amendments") List<ReportAmendmentDto> amendments,
            @JsonProperty("resolution_decisions") List<ReportResolutionDecisionDto> resolutionDecisions,
            @JsonProperty("unresolved_conflicts") List<ReportResolutionDecisionDto> unresolvedConflicts
    ) {
        static CorrigendumHistoryDto from(CorrigendumHistory h) {
            return new CorrigendumHistoryDto(
                    h.corrigenda().stream().map(ReportCorrigendumDto::from).toList(),
                    h.amendments().stream().map(ReportAmendmentDto::from).toList(),
                    h.resolutionDecisions().stream().map(ReportResolutionDecisionDto::from).toList(),
                    h.unresolvedConflicts().stream().map(ReportResolutionDecisionDto::from).toList());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportWarningDto(
            @JsonProperty("warning_id") UUID warningId,
            @JsonProperty("severity") WarningSeverity severity,
            @JsonProperty("warning_type") WarningType warningType,
            @JsonProperty("target_type") ExtractedValueTargetType targetType,
            @JsonProperty("target_id") UUID targetId,
            @JsonProperty("message") String message,
            @JsonProperty("resolution_status") String resolutionStatus,
            @JsonProperty("primary_source") ReportSourceSummaryDto primarySource,
            @JsonProperty("secondary_source") ReportSourceSummaryDto secondarySource
    ) {
        static ReportWarningDto from(ReportWarning w) {
            return new ReportWarningDto(
                    w.warningId(), w.severity(), w.warningType(), w.targetType(), w.targetId(),
                    w.message(), w.resolutionStatus(), ReportSourceSummaryDto.from(w.primarySource()),
                    ReportSourceSummaryDto.from(w.secondarySource()));
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReportSourceSummaryDto(
            @JsonProperty("document_id") UUID documentId,
            @JsonProperty("document_name") String documentName,
            @JsonProperty("source_reference") SourceReferenceDto sourceReference
    ) {
        static ReportSourceSummaryDto from(ReportSourceSummary s) {
            return s == null ? null : new ReportSourceSummaryDto(
                    s.documentId(), s.documentName(), toSourceRefDto(s.sourceReference()));
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ExtractionSummaryDto(
            @JsonProperty("total_uploaded_documents") int totalUploadedDocuments,
            @JsonProperty("processed_documents") int processedDocuments,
            @JsonProperty("pending_documents") int pendingDocuments,
            @JsonProperty("failed_documents") int failedDocuments,
            @JsonProperty("identified_pumps") int identifiedPumps,
            @JsonProperty("active_pumps") int activePumps,
            @JsonProperty("withdrawn_pumps") int withdrawnPumps,
            @JsonProperty("extracted_pump_parameters") int extractedPumpParameters,
            @JsonProperty("extracted_bid_conditions") int extractedBidConditions,
            @JsonProperty("required_documents_count") int requiredDocumentsCount,
            @JsonProperty("corrigenda_identified") int corrigendaIdentified,
            @JsonProperty("amendments_parsed") int amendmentsParsed,
            @JsonProperty("resolution_decisions_count") int resolutionDecisionsCount,
            @JsonProperty("unresolved_conflicts") int unresolvedConflicts,
            @JsonProperty("validation_warnings") int validationWarnings,
            @JsonProperty("critical_warnings") int criticalWarnings
    ) {
        static ExtractionSummaryDto from(ExtractionSummary s) {
            return new ExtractionSummaryDto(
                    s.totalUploadedDocuments(), s.processedDocuments(), s.pendingDocuments(), s.failedDocuments(),
                    s.identifiedPumps(), s.activePumps(), s.withdrawnPumps(), s.extractedPumpParameters(),
                    s.extractedBidConditions(), s.requiredDocumentsCount(), s.corrigendaIdentified(),
                    s.amendmentsParsed(), s.resolutionDecisionsCount(), s.unresolvedConflicts(),
                    s.validationWarnings(), s.criticalWarnings());
        }
    }

    private static SourceReferenceDto toSourceRefDto(ReportSourceCoordinates c) {
        if (c == null) {
            return null;
        }
        return new SourceReferenceDto(
                c.sourceReferenceId(), c.sourceType(), c.pageNumber(), c.sheetName(),
                c.sectionName(), c.tableIndex(), c.rowIndex(), c.columnIndex(),
                c.cellCoordinate(), c.extractionConfidence(), c.rawExcerpt());
    }
}

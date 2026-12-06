package com.analyzertensor.tis.api.bid;

import com.analyzertensor.tis.api.pump.PumpExtractionResponse.PumpWarningDto;
import com.analyzertensor.tis.api.tender.ExtractedContentDto.SourceReferenceDto;
import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.BidderApplicability;
import com.analyzertensor.tis.common.enums.ComparisonOperator;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.LogicalOperator;
import com.analyzertensor.tis.common.enums.RequirementLevel;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.enums.SubmissionDateType;
import com.analyzertensor.tis.extraction.bid.BidConditionExtractionOrchestrator.BidExtractionSnapshot;
import com.analyzertensor.tis.persistence.entity.BidConditionEntity;
import com.analyzertensor.tis.persistence.entity.BidDocumentRequirementEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Structured API response DTO exposing extracted bid eligibility conditions,
 * nested compound AND/OR qualification trees, document checklist requirements,
 * historical value ledgers, source references, and validation warnings.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BidConditionExtractionResponse(
        @JsonProperty("tender_id") UUID tenderId,
        @JsonProperty("condition_count") int conditionCount,
        @JsonProperty("document_requirement_count") int documentRequirementCount,
        @JsonProperty("warning_count") int warningCount,
        @JsonProperty("bid_conditions") List<BidConditionDto> bidConditions,
        @JsonProperty("document_requirements") List<DocumentRequirementDto> documentRequirements,
        @JsonProperty("validation_warnings") List<PumpWarningDto> validationWarnings
) {

    public static BidConditionExtractionResponse from(BidExtractionSnapshot snapshot) {
        Map<UUID, List<BidConditionEntity>> childrenByParentId = snapshot.allConditions().stream()
                .filter(c -> c.getParentCondition() != null)
                .collect(Collectors.groupingBy(c -> c.getParentCondition().getId()));

        java.util.Set<UUID> matchedParentIds = snapshot.filteredConditions().stream()
                .filter(c -> c.getParentCondition() == null)
                .map(BidConditionEntity::getId)
                .collect(Collectors.toSet());

        List<BidConditionEntity> topLevel = snapshot.filteredConditions().stream()
                .filter(c -> c.getParentCondition() == null
                        || !matchedParentIds.contains(c.getParentCondition().getId()))
                .toList();

        List<BidConditionDto> conditionDtos = topLevel.stream()
                .map(c -> BidConditionDto.from(c, childrenByParentId, snapshot.valuesByTargetId()))
                .toList();

        List<DocumentRequirementDto> docReqDtos = snapshot.documentRequirements().stream()
                .map(DocumentRequirementDto::from)
                .toList();

        List<PumpWarningDto> warningDtos = snapshot.warnings().stream()
                .map(PumpWarningDto::from)
                .toList();

        return new BidConditionExtractionResponse(
                snapshot.tenderId(),
                conditionDtos.size(),
                docReqDtos.size(),
                warningDtos.size(),
                conditionDtos,
                docReqDtos,
                warningDtos
        );
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BidConditionDto(
            @JsonProperty("id") UUID id,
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
            @JsonProperty("confidence") BigDecimal confidence,
            @JsonProperty("evidence_text") String evidenceText,
            @JsonProperty("interpretation_notes") String interpretationNotes,
            @JsonProperty("effective_value_id") UUID effectiveValueId,
            @JsonProperty("values") List<ConditionValueDto> values,
            @JsonProperty("child_conditions") List<BidConditionDto> childConditions,
            @JsonProperty("source_reference") SourceReferenceDto sourceReference
    ) {
        public static BidConditionDto from(
                BidConditionEntity entity,
                Map<UUID, List<BidConditionEntity>> childrenByParentId,
                Map<UUID, List<ExtractedValueEntity>> valuesByTargetId) {
            List<BidConditionDto> childDtos = childrenByParentId.getOrDefault(entity.getId(), List.of()).stream()
                    .map(child -> from(child, childrenByParentId, valuesByTargetId))
                    .toList();

            List<ConditionValueDto> valueDtos = valuesByTargetId.getOrDefault(entity.getId(), List.of()).stream()
                    .map(ConditionValueDto::from)
                    .toList();

            return new BidConditionDto(
                    entity.getId(),
                    entity.getConditionCode(),
                    entity.getParentCondition() == null ? null : entity.getParentCondition().getId(),
                    entity.getCategory(),
                    entity.getSubType(),
                    entity.getTitle(),
                    entity.getOriginalText(),
                    entity.getStructuredSummary(),
                    entity.getRequirementLevel(),
                    entity.getApplicability(),
                    entity.getLogicalOperator(),
                    entity.getGroupOrder(),
                    entity.getThresholdOperator(),
                    entity.getThresholdWording(),
                    entity.getAmountNumeric(),
                    entity.getCurrencyCode(),
                    entity.getNormalizedAmount(),
                    entity.getPercentageValue(),
                    entity.getDurationValue(),
                    entity.getDurationUnit(),
                    entity.getRequiredCount(),
                    entity.getFinancialYearRange(),
                    entity.getEventDateType(),
                    entity.getEventTimestampText(),
                    entity.getLocationText(),
                    entity.getPaymentMethods(),
                    entity.getExceptionsExemptions(),
                    entity.getClauseNumber(),
                    entity.getExtractionStatus(),
                    entity.getConfidence(),
                    entity.getEvidenceText(),
                    entity.getInterpretationNotes(),
                    entity.getEffectiveValueId(),
                    valueDtos,
                    childDtos.isEmpty() ? null : childDtos,
                    entity.getPrimarySourceReference() == null ? null : SourceReferenceDto.from(entity.getPrimarySourceReference())
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ConditionValueDto(
            @JsonProperty("id") UUID id,
            @JsonProperty("document_id") UUID documentId,
            @JsonProperty("document_name") String documentName,
            @JsonProperty("document_role") DocumentRole documentRole,
            @JsonProperty("precedence_rank") Short precedenceRank,
            @JsonProperty("corrigendum_id") UUID corrigendumId,
            @JsonProperty("raw_value") String rawValue,
            @JsonProperty("normalized_value") String normalizedValue,
            @JsonProperty("normalized_numeric") BigDecimal normalizedNumeric,
            @JsonProperty("unit_original") String unitOriginal,
            @JsonProperty("unit_normalized") String unitNormalized,
            @JsonProperty("extraction_status") ExtractionValueStatus extractionStatus,
            @JsonProperty("resolution_state") ResolutionState resolutionState,
            @JsonProperty("supersedes_value_id") UUID supersedesValueId,
            @JsonProperty("interpretation_notes") String interpretationNotes,
            @JsonProperty("source_reference") SourceReferenceDto sourceReference
    ) {
        public static ConditionValueDto from(ExtractedValueEntity val) {
            return new ConditionValueDto(
                    val.getId(),
                    val.getSourceReference() == null ? null : val.getSourceReference().getDocument().getId(),
                    val.getSourceReference() == null ? null : val.getSourceReference().getDocument().getOriginalFilename(),
                    val.getSourceReference() == null ? null : val.getSourceReference().getDocument().getDocumentRole(),
                    val.getPrecedenceRank(),
                    val.getCorrigendumId(),
                    val.getRawValue(),
                    val.getNormalizedValue(),
                    val.getNormalizedNumeric(),
                    val.getUnitOriginal(),
                    val.getUnitNormalized(),
                    val.getExtractionStatus(),
                    val.getResolutionState(),
                    val.getSupersedesValueId(),
                    val.getInterpretationNotes(),
                    val.getSourceReference() == null ? null : SourceReferenceDto.from(val.getSourceReference())
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DocumentRequirementDto(
            @JsonProperty("id") UUID id,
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
            @JsonProperty("source_reference") SourceReferenceDto sourceReference
    ) {
        public static DocumentRequirementDto from(BidDocumentRequirementEntity entity) {
            return new DocumentRequirementDto(
                    entity.getId(),
                    entity.getRequirementCode(),
                    entity.getBidCondition() == null ? null : entity.getBidCondition().getId(),
                    entity.getDocumentName(),
                    entity.getPurpose(),
                    entity.getRequirementLevel(),
                    entity.getApplicableBidderCategory(),
                    entity.getRelatedCriterion(),
                    entity.getIssuingAuthority(),
                    entity.getSubmissionStage(),
                    entity.getClauseNumber(),
                    entity.getOriginalWording(),
                    entity.getExtractionStatus(),
                    entity.getConfidence(),
                    entity.getInterpretationNotes(),
                    entity.getPrimarySourceReference() == null ? null : SourceReferenceDto.from(entity.getPrimarySourceReference())
            );
        }
    }
}

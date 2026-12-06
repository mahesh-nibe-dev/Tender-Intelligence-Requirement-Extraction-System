package com.analyzertensor.tis.api.corrigendum;

import com.analyzertensor.tis.api.pump.PumpExtractionResponse.PumpWarningDto;
import com.analyzertensor.tis.api.tender.ExtractedContentDto.SourceReferenceDto;
import com.analyzertensor.tis.common.enums.AmendmentAction;
import com.analyzertensor.tis.common.enums.AmendmentAssociationStatus;
import com.analyzertensor.tis.common.enums.CorrigendumType;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.ResolutionDecisionStatus;
import com.analyzertensor.tis.common.enums.ResolutionRule;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.corrigendum.CorrigendumResolutionOrchestrator.ResolutionSnapshot;
import com.analyzertensor.tis.persistence.entity.AmendmentItemEntity;
import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.entity.ResolutionDecisionEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Complete Phase 5 resolution snapshot DTO showing document precedence, corrigenda,
 * amendment items, resolution decisions with candidate histories, and warnings.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ResolutionResponse(
        @JsonProperty("tender_id") UUID tenderId,
        @JsonProperty("corrigendum_count") int corrigendumCount,
        @JsonProperty("amendment_count") int amendmentCount,
        @JsonProperty("decision_count") int decisionCount,
        @JsonProperty("conflict_count") int conflictCount,
        @JsonProperty("warning_count") int warningCount,
        @JsonProperty("documents") List<ClassifiedDocumentDto> documents,
        @JsonProperty("corrigenda") List<CorrigendumSummaryDto> corrigenda,
        @JsonProperty("amendments") List<AmendmentItemDto> amendments,
        @JsonProperty("decisions") List<ResolutionDecisionDto> decisions,
        @JsonProperty("effective_pumps") List<EffectivePumpSummaryDto> effectivePumps,
        @JsonProperty("warnings") List<PumpWarningDto> warnings
) {

    public static ResolutionResponse from(ResolutionSnapshot snapshot, ObjectMapper objectMapper) {
        Map<UUID, ExtractedValueEntity> valueById = snapshot.values().stream()
                .collect(Collectors.toMap(ExtractedValueEntity::getId, v -> v, (a, b) -> a));

        Map<UUID, List<PumpParameterEntity>> paramsByPumpId = snapshot.parameters().stream()
                .collect(Collectors.groupingBy(p -> p.getPumpRequirement().getId()));

        List<ClassifiedDocumentDto> docDtos = snapshot.documents().stream()
                .map(ClassifiedDocumentDto::from)
                .toList();

        List<CorrigendumSummaryDto> corrDtos = snapshot.corrigenda().stream()
                .map(CorrigendumSummaryDto::from)
                .toList();

        List<AmendmentItemDto> amendmentDtos = snapshot.amendments().stream()
                .map(AmendmentItemDto::from)
                .toList();

        List<ResolutionDecisionDto> decisionDtos = snapshot.decisions().stream()
                .map(d -> ResolutionDecisionDto.from(d, valueById, objectMapper))
                .toList();

        int conflictCount = (int) snapshot.decisions().stream()
                .filter(d -> d.getResolutionStatus() == ResolutionDecisionStatus.CONFLICTING
                        || d.getResolutionStatus() == ResolutionDecisionStatus.AMBIGUOUS)
                .count();

        List<EffectivePumpSummaryDto> pumpDtos = snapshot.pumps().stream()
                .map(p -> EffectivePumpSummaryDto.from(
                        p, paramsByPumpId.getOrDefault(p.getId(), List.of()), valueById))
                .toList();

        List<PumpWarningDto> warningDtos = snapshot.warnings().stream()
                .map(PumpWarningDto::from)
                .toList();

        return new ResolutionResponse(
                snapshot.tenderId(),
                corrDtos.size(),
                amendmentDtos.size(),
                decisionDtos.size(),
                conflictCount,
                warningDtos.size(),
                docDtos,
                corrDtos,
                amendmentDtos,
                decisionDtos,
                pumpDtos,
                warningDtos
        );
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ClassifiedDocumentDto(
            @JsonProperty("document_id") UUID documentId,
            @JsonProperty("original_filename") String originalFilename,
            @JsonProperty("document_role") DocumentRole documentRole,
            @JsonProperty("precedence_rank") Short precedenceRank,
            @JsonProperty("corrigendum_sequence") Integer corrigendumSequence
    ) {
        public static ClassifiedDocumentDto from(TenderDocumentEntity doc) {
            return new ClassifiedDocumentDto(
                    doc.getId(),
                    doc.getOriginalFilename(),
                    doc.getDocumentRole(),
                    doc.getPrecedenceRank(),
                    doc.getCorrigendumSequence()
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CorrigendumSummaryDto(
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
        public static CorrigendumSummaryDto from(CorrigendumEntity entity) {
            return new CorrigendumSummaryDto(
                    entity.getId(),
                    entity.getDocument().getId(),
                    entity.getDocument().getOriginalFilename(),
                    entity.getCorrigendumType(),
                    entity.getCorrigendumNumber(),
                    entity.getIssueDate(),
                    entity.getSequenceOrder(),
                    entity.getTitle(),
                    entity.getClassificationConfidence(),
                    entity.getClassificationEvidence(),
                    entity.getSourceReference() == null ? null : SourceReferenceDto.from(entity.getSourceReference())
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AmendmentItemDto(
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
        public static AmendmentItemDto from(AmendmentItemEntity item) {
            return new AmendmentItemDto(
                    item.getId(),
                    item.getCorrigendum().getId(),
                    item.getAmendmentAction(),
                    item.getTargetType(),
                    item.getTargetId(),
                    item.getTargetPumpTag(),
                    item.getTargetPumpName(),
                    item.getTargetParameterName(),
                    item.getTargetClauseReference(),
                    item.getOriginalTextExcerpt(),
                    item.getRevisedRawValue(),
                    item.getRevisedNormalizedValue(),
                    item.getRevisedUnit(),
                    item.getClarificationNotes(),
                    item.getAssociationStatus(),
                    item.getAssociationConfidence(),
                    item.getAssociationEvidence(),
                    item.getGeneratedValueId(),
                    item.getSourceReference() == null ? null : SourceReferenceDto.from(item.getSourceReference())
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ResolutionDecisionDto(
            @JsonProperty("id") UUID id,
            @JsonProperty("target_type") ExtractedValueTargetType targetType,
            @JsonProperty("target_id") UUID targetId,
            @JsonProperty("logical_requirement_label") String logicalRequirementLabel,
            @JsonProperty("resolution_status") ResolutionDecisionStatus resolutionStatus,
            @JsonProperty("rule_applied") ResolutionRule ruleApplied,
            @JsonProperty("selected_effective_value_id") UUID selectedEffectiveValueId,
            @JsonProperty("selected_effective_value") CandidateValueSummaryDto selectedEffectiveValue,
            @JsonProperty("previous_effective_value_id") UUID previousEffectiveValueId,
            @JsonProperty("candidate_values") List<CandidateValueSummaryDto> candidateValues,
            @JsonProperty("precedence_comparison") String precedenceComparison,
            @JsonProperty("amendment_relationship") String amendmentRelationship,
            @JsonProperty("explanation") String explanation,
            @JsonProperty("ambiguity_notes") String ambiguityNotes,
            @JsonProperty("resolved_at") Instant resolvedAt
    ) {
        public static ResolutionDecisionDto from(
                ResolutionDecisionEntity entity,
                Map<UUID, ExtractedValueEntity> valueById,
                ObjectMapper objectMapper) {
            List<UUID> candidateIds = parseUuidList(entity.getCandidateValueIdsJson(), objectMapper);
            List<CandidateValueSummaryDto> candidates = candidateIds.stream()
                    .map(valueById::get)
                    .filter(java.util.Objects::nonNull)
                    .map(CandidateValueSummaryDto::from)
                    .toList();

            ExtractedValueEntity selected = entity.getSelectedEffectiveValueId() != null
                    ? valueById.get(entity.getSelectedEffectiveValueId())
                    : null;

            return new ResolutionDecisionDto(
                    entity.getId(),
                    entity.getTargetType(),
                    entity.getTargetId(),
                    entity.getLogicalRequirementLabel(),
                    entity.getResolutionStatus(),
                    entity.getRuleApplied(),
                    entity.getSelectedEffectiveValueId(),
                    selected == null ? null : CandidateValueSummaryDto.from(selected),
                    entity.getPreviousEffectiveValueId(),
                    candidates,
                    entity.getPrecedenceComparison(),
                    entity.getAmendmentRelationship(),
                    entity.getExplanation(),
                    entity.getAmbiguityNotes(),
                    entity.getResolvedAt()
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CandidateValueSummaryDto(
            @JsonProperty("id") UUID id,
            @JsonProperty("document_id") UUID documentId,
            @JsonProperty("document_name") String documentName,
            @JsonProperty("document_role") DocumentRole documentRole,
            @JsonProperty("precedence_rank") Short precedenceRank,
            @JsonProperty("corrigendum_id") UUID corrigendumId,
            @JsonProperty("raw_value") String rawValue,
            @JsonProperty("normalized_value") String normalizedValue,
            @JsonProperty("unit_original") String unitOriginal,
            @JsonProperty("unit_normalized") String unitNormalized,
            @JsonProperty("resolution_state") ResolutionState resolutionState,
            @JsonProperty("supersedes_value_id") UUID supersedesValueId,
            @JsonProperty("interpretation_notes") String interpretationNotes,
            @JsonProperty("source_reference") SourceReferenceDto sourceReference
    ) {
        public static CandidateValueSummaryDto from(ExtractedValueEntity val) {
            TenderDocumentEntity doc = val.getSourceReference() != null
                    ? val.getSourceReference().getDocument()
                    : null;
            return new CandidateValueSummaryDto(
                    val.getId(),
                    doc != null ? doc.getId() : null,
                    doc != null ? doc.getOriginalFilename() : null,
                    doc != null ? doc.getDocumentRole() : null,
                    val.getPrecedenceRank(),
                    val.getCorrigendumId(),
                    val.getRawValue(),
                    val.getNormalizedValue(),
                    val.getUnitOriginal(),
                    val.getUnitNormalized(),
                    val.getResolutionState(),
                    val.getSupersedesValueId(),
                    val.getInterpretationNotes(),
                    val.getSourceReference() != null ? SourceReferenceDto.from(val.getSourceReference()) : null
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EffectivePumpSummaryDto(
            @JsonProperty("pump_id") UUID pumpId,
            @JsonProperty("pump_code") String pumpCode,
            @JsonProperty("pump_name") String pumpName,
            @JsonProperty("pump_tag") String pumpTag,
            @JsonProperty("quantity_value") Integer quantityValue,
            @JsonProperty("quantity_status") ExtractionValueStatus quantityStatus,
            @JsonProperty("quantity_source_wording") String quantitySourceWording,
            @JsonProperty("parameters") List<EffectiveParameterDto> parameters
    ) {
        public static EffectivePumpSummaryDto from(
                PumpRequirementEntity pump,
                List<PumpParameterEntity> params,
                Map<UUID, ExtractedValueEntity> valueById) {
            List<EffectiveParameterDto> paramDtos = params.stream()
                    .map(p -> {
                        ExtractedValueEntity eff = p.getEffectiveValueId() != null
                                ? valueById.get(p.getEffectiveValueId())
                                : null;
                        return new EffectiveParameterDto(
                                p.getId(),
                                p.getParameterName(),
                                p.getDisplayLabel(),
                                p.getExtractionStatus(),
                                p.getEffectiveValueId(),
                                eff == null ? null : eff.getRawValue(),
                                eff == null ? null : eff.getNormalizedValue(),
                                eff == null ? null : eff.getUnitNormalized(),
                                eff == null ? null : eff.getResolutionState(),
                                eff != null && eff.getSourceReference() != null && eff.getSourceReference().getDocument() != null
                                        ? eff.getSourceReference().getDocument().getOriginalFilename()
                                        : null
                        );
                    })
                    .toList();
            return new EffectivePumpSummaryDto(
                    pump.getId(),
                    pump.getPumpCode(),
                    pump.getPumpName(),
                    pump.getPumpTag(),
                    pump.getQuantityValue(),
                    pump.getQuantityStatus(),
                    pump.getQuantitySourceWording(),
                    paramDtos
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EffectiveParameterDto(
            @JsonProperty("parameter_id") UUID parameterId,
            @JsonProperty("parameter_name") String parameterName,
            @JsonProperty("display_label") String displayLabel,
            @JsonProperty("extraction_status") ExtractionValueStatus extractionStatus,
            @JsonProperty("effective_value_id") UUID effectiveValueId,
            @JsonProperty("raw_value") String rawValue,
            @JsonProperty("normalized_value") String normalizedValue,
            @JsonProperty("unit_normalized") String unitNormalized,
            @JsonProperty("resolution_state") ResolutionState resolutionState,
            @JsonProperty("source_document") String sourceDocument
    ) {
    }

    private static List<UUID> parseUuidList(String json, ObjectMapper mapper) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return mapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ignored) {
            return List.of();
        }
    }
}

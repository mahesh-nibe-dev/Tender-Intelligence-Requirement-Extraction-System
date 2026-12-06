package com.analyzertensor.tis.api.pump;

import com.analyzertensor.tis.api.tender.ExtractedContentDto.SourceReferenceDto;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.ParameterGroup;
import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.extraction.pump.PumpExtractionOrchestrator.PumpExtractionSnapshot;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.ValidationWarningEntity;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Structured JSON response containing extracted pump requirements, dynamic parameters,
 * value history, source references, and validation warnings.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PumpExtractionResponse(
        @JsonProperty("tender_id") UUID tenderId,
        @JsonProperty("pump_count") int pumpCount,
        @JsonProperty("total_pump_units") int totalPumpUnits,
        @JsonProperty("warning_count") int warningCount,
        @JsonProperty("pump_requirements") List<PumpRequirementDto> pumpRequirements,
        @JsonProperty("validation_warnings") List<PumpWarningDto> validationWarnings
) {

    public static PumpExtractionResponse from(PumpExtractionSnapshot snapshot, ObjectMapper objectMapper) {
        List<PumpRequirementDto> pumpDtos = snapshot.pumps().stream()
                .map(p -> toPumpDto(p, snapshot, objectMapper))
                .toList();

        int totalUnits = snapshot.pumps().stream()
                .map(PumpRequirementEntity::getQuantityValue)
                .filter(java.util.Objects::nonNull)
                .mapToInt(Integer::intValue)
                .sum();

        List<PumpWarningDto> warningDtos = snapshot.warnings().stream()
                .map(PumpWarningDto::from)
                .toList();

        return new PumpExtractionResponse(
                snapshot.tenderId(),
                pumpDtos.size(),
                totalUnits,
                warningDtos.size(),
                pumpDtos,
                warningDtos
        );
    }

    private static PumpRequirementDto toPumpDto(
            PumpRequirementEntity pump,
            PumpExtractionSnapshot snapshot,
            ObjectMapper objectMapper) {
        List<ExtractedValueEntity> qtyValues = snapshot.valuesByTargetId()
                .getOrDefault(pump.getId(), List.of());

        List<PumpParameterEntity> params = snapshot.parametersByPumpId()
                .getOrDefault(pump.getId(), List.of());

        List<PumpParameterDto> paramDtos = params.stream()
                .map(pp -> {
                    List<ExtractedValueEntity> vals = snapshot.valuesByTargetId()
                            .getOrDefault(pp.getId(), List.of());
                    return PumpParameterDto.from(pp, vals);
                })
                .toList();

        List<String> specialReqs = parseStringList(pump.getSpecialRequirements(), objectMapper);

        return new PumpRequirementDto(
                pump.getId(),
                pump.getPumpCode(),
                pump.getPumpName(),
                pump.getPumpTag() != null ? pump.getPumpTag() : "NOT_STATED",
                pump.getPumpCategory(),
                pump.getConfiguration(),
                pump.getClassificationConfidence(),
                pump.getClassificationEvidence(),
                new QuantityDto(
                        pump.getQuantityValue(),
                        pump.getWorkingCount(),
                        pump.getStandbyCount(),
                        pump.getQuantityStatus(),
                        pump.getQuantitySourceWording(),
                        qtyValues.stream().map(ValueEvidenceDto::from).toList()
                ),
                paramDtos,
                specialReqs,
                toSourceDto(pump.getPrimarySourceReference())
        );
    }

    private static List<String> parseStringList(String json, ObjectMapper mapper) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return mapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of(json);
        }
    }

    private static SourceDto toSourceDto(SourceReferenceEntity sr) {
        if (sr == null) {
            return null;
        }
        String docName = sr.getDocument() != null ? sr.getDocument().getOriginalFilename() : null;
        UUID docId = sr.getDocument() != null ? sr.getDocument().getId() : null;
        return new SourceDto(docId, docName, SourceReferenceDto.from(sr));
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PumpRequirementDto(
            @JsonProperty("pump_id") UUID pumpId,
            @JsonProperty("pump_code") String pumpCode,
            @JsonProperty("pump_name") String pumpName,
            @JsonProperty("pump_tag") String pumpTag,
            @JsonProperty("pump_category") PumpCategory pumpCategory,
            String configuration,
            @JsonProperty("classification_confidence") BigDecimal classificationConfidence,
            @JsonProperty("classification_evidence") String classificationEvidence,
            QuantityDto quantity,
            List<PumpParameterDto> parameters,
            @JsonProperty("special_requirements") List<String> specialRequirements,
            @JsonProperty("primary_source") SourceDto primarySource
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record QuantityDto(
            Integer total,
            Integer working,
            Integer standby,
            ExtractionValueStatus status,
            @JsonProperty("source_wording") String sourceWording,
            List<ValueEvidenceDto> values
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PumpParameterDto(
            @JsonProperty("parameter_id") UUID parameterId,
            ParameterGroup group,
            @JsonProperty("parameter_name") String parameterName,
            @JsonProperty("display_label") String displayLabel,
            @JsonProperty("extraction_status") ExtractionValueStatus extractionStatus,
            @JsonProperty("effective_value_id") UUID effectiveValueId,
            List<ValueEvidenceDto> values
    ) {
        public static PumpParameterDto from(PumpParameterEntity pp, List<ExtractedValueEntity> vals) {
            return new PumpParameterDto(
                    pp.getId(),
                    pp.getParameterGroup(),
                    pp.getParameterName(),
                    pp.getDisplayLabel(),
                    pp.getExtractionStatus(),
                    pp.getEffectiveValueId(),
                    vals.stream().map(ValueEvidenceDto::from).toList()
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ValueEvidenceDto(
            @JsonProperty("value_id") UUID valueId,
            @JsonProperty("raw_value") String rawValue,
            @JsonProperty("normalized_value") String normalizedValue,
            @JsonProperty("normalized_numeric") BigDecimal normalizedNumeric,
            @JsonProperty("unit_original") String unitOriginal,
            @JsonProperty("unit_normalized") String unitNormalized,
            @JsonProperty("extraction_status") ExtractionValueStatus extractionStatus,
            @JsonProperty("resolution_state") ResolutionState resolutionState,
            BigDecimal confidence,
            @JsonProperty("evidence_text") String evidenceText,
            @JsonProperty("interpretation_notes") String interpretationNotes,
            SourceDto source
    ) {
        public static ValueEvidenceDto from(ExtractedValueEntity ev) {
            return new ValueEvidenceDto(
                    ev.getId(),
                    ev.getRawValue(),
                    ev.getNormalizedValue(),
                    ev.getNormalizedNumeric(),
                    ev.getUnitOriginal(),
                    ev.getUnitNormalized(),
                    ev.getExtractionStatus(),
                    ev.getResolutionState(),
                    ev.getConfidence(),
                    ev.getEvidenceText(),
                    ev.getInterpretationNotes(),
                    toSourceDto(ev.getSourceReference())
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SourceDto(
            @JsonProperty("document_id") UUID documentId,
            @JsonProperty("document_name") String documentName,
            @JsonProperty("coordinates") SourceReferenceDto coordinates
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PumpWarningDto(
            @JsonProperty("warning_id") UUID warningId,
            WarningSeverity severity,
            @JsonProperty("warning_type") WarningType warningType,
            @JsonProperty("target_type") ExtractedValueTargetType targetType,
            @JsonProperty("target_id") UUID targetId,
            String message,
            @JsonProperty("details_json") String detailsJson,
            @JsonProperty("primary_source") SourceDto primarySource,
            @JsonProperty("secondary_source") SourceDto secondarySource
    ) {
        public static PumpWarningDto from(ValidationWarningEntity w) {
            return new PumpWarningDto(
                    w.getId(),
                    w.getSeverity(),
                    w.getWarningType(),
                    w.getTargetType(),
                    w.getTargetId(),
                    w.getMessage(),
                    w.getDetailsJson(),
                    toSourceDto(w.getPrimarySourceReference()),
                    toSourceDto(w.getSecondarySourceReference())
            );
        }
    }
}

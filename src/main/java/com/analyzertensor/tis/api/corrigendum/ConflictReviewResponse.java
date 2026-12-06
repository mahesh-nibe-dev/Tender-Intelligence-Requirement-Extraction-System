package com.analyzertensor.tis.api.corrigendum;

import com.analyzertensor.tis.api.corrigendum.ResolutionResponse.AmendmentItemDto;
import com.analyzertensor.tis.api.corrigendum.ResolutionResponse.ResolutionDecisionDto;
import com.analyzertensor.tis.api.pump.PumpExtractionResponse.PumpWarningDto;
import com.analyzertensor.tis.corrigendum.CorrigendumResolutionOrchestrator.ConflictReviewSnapshot;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Response DTO highlighting unresolved conflicts, ambiguous associations, and withdrawals
 * requiring engineering or commercial review.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ConflictReviewResponse(
        @JsonProperty("tender_id") UUID tenderId,
        @JsonProperty("flagged_decision_count") int flaggedDecisionCount,
        @JsonProperty("unresolved_amendment_count") int unresolvedAmendmentCount,
        @JsonProperty("warning_count") int warningCount,
        @JsonProperty("flagged_decisions") List<ResolutionDecisionDto> flaggedDecisions,
        @JsonProperty("unresolved_amendments") List<AmendmentItemDto> unresolvedAmendments,
        @JsonProperty("warnings") List<PumpWarningDto> warnings
) {

    public static ConflictReviewResponse from(ConflictReviewSnapshot snapshot, ObjectMapper objectMapper) {
        Map<UUID, ExtractedValueEntity> flatValues = snapshot.valuesById().entrySet().stream()
                .filter(e -> !e.getValue().isEmpty())
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().get(0)));

        List<ResolutionDecisionDto> flaggedDtos = snapshot.flaggedDecisions().stream()
                .map(d -> ResolutionDecisionDto.from(d, flatValues, objectMapper))
                .toList();

        List<AmendmentItemDto> unresolvedDtos = snapshot.unresolvedAmendments().stream()
                .map(AmendmentItemDto::from)
                .toList();

        List<PumpWarningDto> warningDtos = snapshot.warnings().stream()
                .map(PumpWarningDto::from)
                .toList();

        return new ConflictReviewResponse(
                snapshot.tenderId(),
                flaggedDtos.size(),
                unresolvedDtos.size(),
                warningDtos.size(),
                flaggedDtos,
                unresolvedDtos,
                warningDtos
        );
    }
}

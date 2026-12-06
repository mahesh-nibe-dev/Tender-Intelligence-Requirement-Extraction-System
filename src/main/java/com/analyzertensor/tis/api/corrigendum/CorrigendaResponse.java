package com.analyzertensor.tis.api.corrigendum;

import com.analyzertensor.tis.api.corrigendum.ResolutionResponse.AmendmentItemDto;
import com.analyzertensor.tis.api.corrigendum.ResolutionResponse.CorrigendumSummaryDto;
import com.analyzertensor.tis.corrigendum.CorrigendumResolutionOrchestrator.ResolutionSnapshot;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Response DTO for listing identified corrigenda and their associated amendment items.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CorrigendaResponse(
        @JsonProperty("tender_id") UUID tenderId,
        @JsonProperty("corrigendum_count") int corrigendumCount,
        @JsonProperty("corrigenda") List<CorrigendumSummaryDto> corrigenda,
        @JsonProperty("amendments") List<AmendmentItemDto> amendments
) {

    public static CorrigendaResponse from(ResolutionSnapshot snapshot) {
        return new CorrigendaResponse(
                snapshot.tenderId(),
                snapshot.corrigenda().size(),
                snapshot.corrigenda().stream().map(CorrigendumSummaryDto::from).toList(),
                snapshot.amendments().stream().map(AmendmentItemDto::from).toList()
        );
    }
}

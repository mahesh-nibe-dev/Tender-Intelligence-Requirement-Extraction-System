package com.analyzertensor.tis.api.tender;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Size;

/**
 * Request payload for creating a new tender workspace.
 */
public record CreateTenderRequest(
        @Size(max = 512, message = "title must not exceed 512 characters")
        String title,

        @JsonProperty("tender_reference_number")
        @Size(max = 128, message = "tender_reference_number must not exceed 128 characters")
        String tenderReferenceNumber,

        @JsonProperty("issuing_authority")
        @Size(max = 256, message = "issuing_authority must not exceed 256 characters")
        String issuingAuthority
) {
}

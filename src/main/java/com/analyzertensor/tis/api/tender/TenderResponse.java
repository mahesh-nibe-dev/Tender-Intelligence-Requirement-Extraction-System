package com.analyzertensor.tis.api.tender;

import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Summary DTO representing a tender workspace.
 */
public record TenderResponse(
        @JsonProperty("tender_id") UUID tenderId,
        String title,
        @JsonProperty("tender_reference_number") String tenderReferenceNumber,
        @JsonProperty("issuing_authority") String issuingAuthority,
        TenderStatus status,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt
) {

    public static TenderResponse from(TenderEntity entity) {
        return new TenderResponse(
                entity.getId(),
                entity.getTitle(),
                entity.getTenderReferenceNumber(),
                entity.getIssuingAuthority(),
                entity.getStatus(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}

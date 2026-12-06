package com.analyzertensor.tis.api.tender;

import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Detailed tender workspace view including document metadata.
 */
public record TenderDetailResponse(
        @JsonProperty("tender_id") UUID tenderId,
        String title,
        @JsonProperty("tender_reference_number") String tenderReferenceNumber,
        @JsonProperty("issuing_authority") String issuingAuthority,
        TenderStatus status,
        @JsonProperty("document_count") int documentCount,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt,
        List<DocumentSummaryDto> documents
) {

    public static TenderDetailResponse from(TenderEntity entity, List<TenderDocumentEntity> documents) {
        List<DocumentSummaryDto> docDtos = documents.stream()
                .map(DocumentSummaryDto::from)
                .toList();
        return new TenderDetailResponse(
                entity.getId(),
                entity.getTitle(),
                entity.getTenderReferenceNumber(),
                entity.getIssuingAuthority(),
                entity.getStatus(),
                docDtos.size(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                docDtos
        );
    }
}

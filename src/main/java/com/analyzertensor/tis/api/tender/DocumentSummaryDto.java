package com.analyzertensor.tis.api.tender;

import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Public metadata view of an ingested tender document. Never exposes internal storage paths.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DocumentSummaryDto(
        @JsonProperty("document_id") UUID documentId,
        String filename,
        String extension,
        @JsonProperty("content_type") String contentType,
        @JsonProperty("size_bytes") long sizeBytes,
        @JsonProperty("sha256_checksum") String sha256Checksum,
        @JsonProperty("document_role") DocumentRole documentRole,
        @JsonProperty("precedence_rank") Short precedenceRank,
        @JsonProperty("page_count") Integer pageCount,
        @JsonProperty("ingestion_status") IngestionStatus ingestionStatus,
        @JsonProperty("failure_reason") String failureReason,
        @JsonProperty("processing_status") DocumentProcessingStatus processingStatus,
        @JsonProperty("processing_error") String processingError,
        @JsonProperty("uploaded_at") Instant uploadedAt,
        @JsonProperty("processed_at") Instant processedAt
) {

    public static DocumentSummaryDto from(TenderDocumentEntity entity) {
        return new DocumentSummaryDto(
                entity.getId(),
                entity.getOriginalFilename(),
                entity.getFileExtension(),
                entity.getContentType(),
                entity.getFileSizeBytes(),
                entity.getSha256Checksum(),
                entity.getDocumentRole(),
                entity.getPrecedenceRank(),
                entity.getPageCount(),
                entity.getIngestionStatus(),
                entity.getFailureReason(),
                entity.getProcessingStatus(),
                entity.getProcessingError(),
                entity.getUploadedAt(),
                entity.getProcessedAt()
        );
    }
}

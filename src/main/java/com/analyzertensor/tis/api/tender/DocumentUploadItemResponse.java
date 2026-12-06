package com.analyzertensor.tis.api.tender;

import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.ingestion.service.DocumentIngestionService.IngestedDocumentResult;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Per-file upload outcome returned in batch ingestion responses.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DocumentUploadItemResponse(
        @JsonProperty("document_id") UUID documentId,
        String filename,
        String extension,
        @JsonProperty("content_type") String contentType,
        @JsonProperty("size_bytes") long sizeBytes,
        @JsonProperty("sha256_checksum") String sha256Checksum,
        @JsonProperty("ingestion_status") IngestionStatus ingestionStatus,
        @JsonProperty("duplicate_of_document_id") UUID duplicateOfDocumentId,
        String message,
        @JsonProperty("uploaded_at") Instant uploadedAt
) {

    public static DocumentUploadItemResponse from(IngestedDocumentResult result) {
        return new DocumentUploadItemResponse(
                result.documentId(),
                result.filename(),
                result.extension(),
                result.contentType(),
                result.sizeBytes(),
                result.sha256Checksum(),
                result.ingestionStatus(),
                result.duplicateOfDocumentId(),
                result.message(),
                result.uploadedAt()
        );
    }
}

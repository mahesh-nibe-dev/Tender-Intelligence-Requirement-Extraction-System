package com.analyzertensor.tis.api.tender;

import com.analyzertensor.tis.ingestion.service.DocumentIngestionService.IngestionBatchResult;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Aggregate response returned after a single- or multi-file tender document upload.
 */
public record DocumentUploadBatchResponse(
        @JsonProperty("tender_id") UUID tenderId,
        @JsonProperty("accepted_count") int acceptedCount,
        @JsonProperty("duplicate_count") int duplicateCount,
        @JsonProperty("rejected_count") int rejectedCount,
        List<DocumentUploadItemResponse> documents
) {

    public static DocumentUploadBatchResponse from(IngestionBatchResult result) {
        List<DocumentUploadItemResponse> items = result.documents().stream()
                .map(DocumentUploadItemResponse::from)
                .toList();
        return new DocumentUploadBatchResponse(
                result.tenderId(),
                result.acceptedCount(),
                result.duplicateCount(),
                result.failedCount(),
                items
        );
    }
}

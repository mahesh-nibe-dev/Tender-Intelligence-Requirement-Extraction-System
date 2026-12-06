package com.analyzertensor.tis.api.tender;

import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.orchestration.TenderProcessingOrchestrator.DocumentProcessingSummaryItem;
import com.analyzertensor.tis.orchestration.TenderProcessingOrchestrator.ProcessingOutcome;
import com.analyzertensor.tis.orchestration.TenderProcessingOrchestrator.TenderProcessingSummary;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Response returned after executing document processing across a tender pack.
 */
public record TenderProcessingResponse(
        @JsonProperty("tender_id") UUID tenderId,
        TenderStatus status,
        @JsonProperty("processed_documents") int processedDocuments,
        @JsonProperty("partial_documents") int partialDocuments,
        @JsonProperty("failed_documents") int failedDocuments,
        @JsonProperty("skipped_documents") int skippedDocuments,
        @JsonProperty("total_segments_extracted") int totalSegmentsExtracted,
        List<DocumentProcessingItemDto> documents
) {

    public static TenderProcessingResponse from(TenderProcessingSummary summary) {
        List<DocumentProcessingItemDto> docs = summary.documents().stream()
                .map(DocumentProcessingItemDto::from)
                .toList();
        return new TenderProcessingResponse(
                summary.tenderId(),
                summary.status(),
                summary.processedDocuments(),
                summary.partialDocuments(),
                summary.failedDocuments(),
                summary.skippedDocuments(),
                summary.totalSegmentsExtracted(),
                docs
        );
    }

    public record DocumentProcessingItemDto(
            @JsonProperty("document_id") UUID documentId,
            String filename,
            ProcessingOutcome outcome,
            @JsonProperty("segments_extracted") int segmentsExtracted,
            String message
    ) {
        public static DocumentProcessingItemDto from(DocumentProcessingSummaryItem item) {
            return new DocumentProcessingItemDto(
                    item.documentId(),
                    item.filename(),
                    item.outcome(),
                    item.segmentsExtracted(),
                    item.message()
            );
        }
    }
}

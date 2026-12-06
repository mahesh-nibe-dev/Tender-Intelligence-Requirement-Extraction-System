package com.analyzertensor.tis.processing.model;

import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import java.util.List;
import java.util.UUID;

/**
 * Aggregated processing result returned by a {@link com.analyzertensor.tis.processing.DocumentProcessor}.
 */
public record DocumentProcessingResult(
        UUID tenderId,
        UUID documentId,
        DocumentProcessingStatus status,
        Integer pageCount,
        List<NormalizedContentSegment> segments,
        String errorSummary
) {

    public static DocumentProcessingResult failed(
            UUID tenderId,
            UUID documentId,
            Integer pageCount,
            String errorSummary) {
        return new DocumentProcessingResult(
                tenderId,
                documentId,
                DocumentProcessingStatus.FAILED,
                pageCount,
                List.of(),
                errorSummary
        );
    }
}

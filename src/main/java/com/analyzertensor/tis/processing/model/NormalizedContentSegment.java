package com.analyzertensor.tis.processing.model;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.enums.SourceType;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Common internal representation for an extracted, source-traceable content segment.
 */
public record NormalizedContentSegment(
        UUID tenderId,
        UUID documentId,
        ContentKind contentType,
        SourceType sourceType,
        String extractedText,
        Integer pageNumber,
        String worksheetName,
        String sectionName,
        Integer tableIndex,
        Integer rowIndex,
        Integer columnIndex,
        String cellCoordinate,
        ExtractionMethod extractionMethod,
        SegmentProcessingStatus processingStatus,
        BigDecimal confidence,
        Map<String, Object> structuredPayload,
        String rawExcerpt
) {
}

package com.analyzertensor.tis.api.tender;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Public view of an extracted normalized content segment with its source coordinates.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ExtractedContentDto(
        @JsonProperty("content_id") UUID contentId,
        @JsonProperty("sequence_order") int sequenceOrder,
        @JsonProperty("content_type") ContentKind contentType,
        @JsonProperty("extraction_method") ExtractionMethod extractionMethod,
        @JsonProperty("processing_status") SegmentProcessingStatus processingStatus,
        @JsonProperty("ocr_used") boolean ocrUsed,
        @JsonProperty("extracted_text") String extractedText,
        @JsonProperty("structured_payload") String structuredPayload,
        @JsonProperty("source_reference") SourceReferenceDto sourceReference
) {

    public static ExtractedContentDto from(ExtractedContentEntity entity) {
        return new ExtractedContentDto(
                entity.getId(),
                entity.getSequenceOrder(),
                entity.getContentKind(),
                entity.getExtractionMethod(),
                entity.getProcessingStatus(),
                entity.isOcrUsed(),
                entity.getRawText(),
                entity.getStructuredPayload(),
                SourceReferenceDto.from(entity.getSourceReference())
        );
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SourceReferenceDto(
            @JsonProperty("source_reference_id") UUID sourceReferenceId,
            @JsonProperty("source_type") SourceType sourceType,
            @JsonProperty("page_number") Integer pageNumber,
            @JsonProperty("sheet_name") String sheetName,
            @JsonProperty("section_name") String sectionName,
            @JsonProperty("table_index") Integer tableIndex,
            @JsonProperty("row_index") Integer rowIndex,
            @JsonProperty("column_index") Integer columnIndex,
            @JsonProperty("cell_coordinate") String cellCoordinate,
            @JsonProperty("extraction_confidence") BigDecimal extractionConfidence,
            @JsonProperty("raw_excerpt") String rawExcerpt
    ) {
        public static SourceReferenceDto from(SourceReferenceEntity sr) {
            return new SourceReferenceDto(
                    sr.getId(),
                    sr.getSourceType(),
                    sr.getPageNumber(),
                    sr.getSheetName(),
                    sr.getSectionName(),
                    sr.getTableIndex(),
                    sr.getRowIndex(),
                    sr.getColumnIndex(),
                    sr.getCellCoordinate(),
                    sr.getExtractionConfidence(),
                    sr.getRawExcerpt()
            );
        }
    }
}

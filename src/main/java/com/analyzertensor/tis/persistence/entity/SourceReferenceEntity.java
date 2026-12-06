package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.SourceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Canonical source-coordinate ledger preserving exact document provenance.
 */
@Entity
@Table(name = "source_references")
public class SourceReferenceEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tender_id", nullable = false, updatable = false)
    private TenderEntity tender;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false, updatable = false)
    private TenderDocumentEntity document;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 32)
    private SourceType sourceType;

    @Column(name = "page_number")
    private Integer pageNumber;

    @Column(name = "section_name", length = 256)
    private String sectionName;

    @Column(name = "clause_number", length = 64)
    private String clauseNumber;

    @Column(name = "table_index")
    private Integer tableIndex;

    @Column(name = "row_index")
    private Integer rowIndex;

    @Column(name = "column_index")
    private Integer columnIndex;

    @Column(name = "sheet_name", length = 128)
    private String sheetName;

    @Column(name = "cell_coordinate", length = 32)
    private String cellCoordinate;

    @Column(name = "raw_excerpt", nullable = false, columnDefinition = "TEXT")
    private String rawExcerpt;

    @Column(name = "extraction_confidence", precision = 5, scale = 4)
    private BigDecimal extractionConfidence;

    protected SourceReferenceEntity() {
    }

    public SourceReferenceEntity(
            UUID id,
            TenderEntity tender,
            TenderDocumentEntity document,
            SourceType sourceType,
            Integer pageNumber,
            String sectionName,
            String clauseNumber,
            Integer tableIndex,
            Integer rowIndex,
            Integer columnIndex,
            String sheetName,
            String cellCoordinate,
            String rawExcerpt,
            BigDecimal extractionConfidence) {
        this.id = id;
        this.tender = tender;
        this.document = document;
        this.sourceType = sourceType;
        this.pageNumber = pageNumber;
        this.sectionName = sectionName;
        this.clauseNumber = clauseNumber;
        this.tableIndex = tableIndex;
        this.rowIndex = rowIndex;
        this.columnIndex = columnIndex;
        this.sheetName = sheetName;
        this.cellCoordinate = cellCoordinate;
        this.rawExcerpt = rawExcerpt;
        this.extractionConfidence = extractionConfidence;
    }

    public UUID getId() {
        return id;
    }

    public TenderEntity getTender() {
        return tender;
    }

    public TenderDocumentEntity getDocument() {
        return document;
    }

    public SourceType getSourceType() {
        return sourceType;
    }

    public Integer getPageNumber() {
        return pageNumber;
    }

    public String getSectionName() {
        return sectionName;
    }

    public String getClauseNumber() {
        return clauseNumber;
    }

    public Integer getTableIndex() {
        return tableIndex;
    }

    public Integer getRowIndex() {
        return rowIndex;
    }

    public Integer getColumnIndex() {
        return columnIndex;
    }

    public String getSheetName() {
        return sheetName;
    }

    public String getCellCoordinate() {
        return cellCoordinate;
    }

    public String getRawExcerpt() {
        return rawExcerpt;
    }

    public BigDecimal getExtractionConfidence() {
        return extractionConfidence;
    }
}

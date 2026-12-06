package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * Normalized structural content block extracted from a tender document.
 */
@Entity
@Table(name = "extracted_contents")
public class ExtractedContentEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tender_id", nullable = false, updatable = false)
    private TenderEntity tender;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false, updatable = false)
    private TenderDocumentEntity document;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_reference_id", nullable = false, updatable = false)
    private SourceReferenceEntity sourceReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "content_kind", nullable = false, length = 32)
    private ContentKind contentKind;

    @Enumerated(EnumType.STRING)
    @Column(name = "extraction_method", nullable = false, length = 32)
    private ExtractionMethod extractionMethod;

    @Enumerated(EnumType.STRING)
    @Column(name = "processing_status", nullable = false, length = 32)
    private SegmentProcessingStatus processingStatus;

    @Column(name = "sequence_order", nullable = false)
    private int sequenceOrder;

    @Column(name = "raw_text", nullable = false, columnDefinition = "TEXT")
    private String rawText;

    @Column(name = "structured_payload", columnDefinition = "TEXT")
    private String structuredPayload;

    @Column(name = "ocr_used", nullable = false)
    private boolean ocrUsed;

    protected ExtractedContentEntity() {
    }

    public ExtractedContentEntity(
            UUID id,
            TenderEntity tender,
            TenderDocumentEntity document,
            SourceReferenceEntity sourceReference,
            ContentKind contentKind,
            ExtractionMethod extractionMethod,
            SegmentProcessingStatus processingStatus,
            int sequenceOrder,
            String rawText,
            String structuredPayload,
            boolean ocrUsed) {
        this.id = id;
        this.tender = tender;
        this.document = document;
        this.sourceReference = sourceReference;
        this.contentKind = contentKind;
        this.extractionMethod = extractionMethod;
        this.processingStatus = processingStatus;
        this.sequenceOrder = sequenceOrder;
        this.rawText = rawText;
        this.structuredPayload = structuredPayload;
        this.ocrUsed = ocrUsed;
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

    public SourceReferenceEntity getSourceReference() {
        return sourceReference;
    }

    public ContentKind getContentKind() {
        return contentKind;
    }

    public ExtractionMethod getExtractionMethod() {
        return extractionMethod;
    }

    public SegmentProcessingStatus getProcessingStatus() {
        return processingStatus;
    }

    public int getSequenceOrder() {
        return sequenceOrder;
    }

    public String getRawText() {
        return rawText;
    }

    public String getStructuredPayload() {
        return structuredPayload;
    }

    public boolean isOcrUsed() {
        return ocrUsed;
    }
}

package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.CorrigendumType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * JPA entity representing an identified corrigendum, addendum, clarification, or revision document.
 */
@Entity
@Table(
        name = "corrigenda",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_corrigenda_tender_doc", columnNames = {"tender_id", "document_id"})
        }
)
public class CorrigendumEntity {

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
    @Column(name = "corrigendum_type", nullable = false, length = 32)
    private CorrigendumType corrigendumType;

    @Column(name = "corrigendum_number", length = 64)
    private String corrigendumNumber;

    @Column(name = "issue_date")
    private LocalDate issueDate;

    @Column(name = "sequence_order", nullable = false)
    private int sequenceOrder;

    @Column(name = "title", length = 512)
    private String title;

    @Column(name = "classification_confidence", precision = 5, scale = 4)
    private BigDecimal classificationConfidence;

    @Column(name = "classification_evidence", columnDefinition = "TEXT")
    private String classificationEvidence;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_reference_id")
    private SourceReferenceEntity sourceReference;

    protected CorrigendumEntity() {
    }

    public CorrigendumEntity(
            UUID id,
            TenderEntity tender,
            TenderDocumentEntity document,
            CorrigendumType corrigendumType,
            String corrigendumNumber,
            LocalDate issueDate,
            int sequenceOrder,
            String title,
            BigDecimal classificationConfidence,
            String classificationEvidence,
            SourceReferenceEntity sourceReference) {
        this.id = id;
        this.tender = tender;
        this.document = document;
        this.corrigendumType = corrigendumType;
        this.corrigendumNumber = corrigendumNumber;
        this.issueDate = issueDate;
        this.sequenceOrder = sequenceOrder;
        this.title = title;
        this.classificationConfidence = classificationConfidence;
        this.classificationEvidence = classificationEvidence;
        this.sourceReference = sourceReference;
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

    public CorrigendumType getCorrigendumType() {
        return corrigendumType;
    }

    public String getCorrigendumNumber() {
        return corrigendumNumber;
    }

    public LocalDate getIssueDate() {
        return issueDate;
    }

    public int getSequenceOrder() {
        return sequenceOrder;
    }

    public String getTitle() {
        return title;
    }

    public BigDecimal getClassificationConfidence() {
        return classificationConfidence;
    }

    public String getClassificationEvidence() {
        return classificationEvidence;
    }

    public SourceReferenceEntity getSourceReference() {
        return sourceReference;
    }
}

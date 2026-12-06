package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.PumpCategory;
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
import java.util.UUID;

/**
 * JPA entity representing an identified pump or pump group within a tender.
 */
@Entity
@Table(
        name = "pump_requirements",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_pump_code", columnNames = {"tender_id", "pump_code"})
        }
)
public class PumpRequirementEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tender_id", nullable = false, updatable = false)
    private TenderEntity tender;

    @Column(name = "pump_code", nullable = false, length = 64)
    private String pumpCode;

    @Column(name = "pump_name", nullable = false, length = 256)
    private String pumpName;

    @Column(name = "pump_tag", length = 128)
    private String pumpTag;

    @Enumerated(EnumType.STRING)
    @Column(name = "pump_category", nullable = false, length = 64)
    private PumpCategory pumpCategory;

    @Column(name = "configuration", length = 256)
    private String configuration;

    @Column(name = "quantity_value")
    private Integer quantityValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "quantity_status", nullable = false, length = 32)
    private ExtractionValueStatus quantityStatus;

    @Column(name = "working_count")
    private Integer workingCount;

    @Column(name = "standby_count")
    private Integer standbyCount;

    @Column(name = "quantity_source_wording", length = 256)
    private String quantitySourceWording;

    @Column(name = "classification_confidence", precision = 5, scale = 4)
    private BigDecimal classificationConfidence;

    @Column(name = "classification_evidence", columnDefinition = "TEXT")
    private String classificationEvidence;

    @Column(name = "special_requirements", columnDefinition = "TEXT")
    private String specialRequirements;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "primary_source_reference_id")
    private SourceReferenceEntity primarySourceReference;

    protected PumpRequirementEntity() {
    }

    public PumpRequirementEntity(
            UUID id,
            TenderEntity tender,
            String pumpCode,
            String pumpName,
            String pumpTag,
            PumpCategory pumpCategory,
            String configuration,
            Integer quantityValue,
            ExtractionValueStatus quantityStatus,
            Integer workingCount,
            Integer standbyCount,
            String quantitySourceWording,
            BigDecimal classificationConfidence,
            String classificationEvidence,
            String specialRequirements,
            SourceReferenceEntity primarySourceReference) {
        this.id = id;
        this.tender = tender;
        this.pumpCode = pumpCode;
        this.pumpName = pumpName;
        this.pumpTag = pumpTag;
        this.pumpCategory = pumpCategory;
        this.configuration = configuration;
        this.quantityValue = quantityValue;
        this.quantityStatus = quantityStatus;
        this.workingCount = workingCount;
        this.standbyCount = standbyCount;
        this.quantitySourceWording = quantitySourceWording;
        this.classificationConfidence = classificationConfidence;
        this.classificationEvidence = classificationEvidence;
        this.specialRequirements = specialRequirements;
        this.primarySourceReference = primarySourceReference;
    }

    public UUID getId() {
        return id;
    }

    public TenderEntity getTender() {
        return tender;
    }

    public String getPumpCode() {
        return pumpCode;
    }

    public String getPumpName() {
        return pumpName;
    }

    public String getPumpTag() {
        return pumpTag;
    }

    public PumpCategory getPumpCategory() {
        return pumpCategory;
    }

    public String getConfiguration() {
        return configuration;
    }

    public Integer getQuantityValue() {
        return quantityValue;
    }

    public void setQuantityValue(Integer quantityValue) {
        this.quantityValue = quantityValue;
    }

    public ExtractionValueStatus getQuantityStatus() {
        return quantityStatus;
    }

    public void setQuantityStatus(ExtractionValueStatus quantityStatus) {
        this.quantityStatus = quantityStatus;
    }

    public Integer getWorkingCount() {
        return workingCount;
    }

    public void setWorkingCount(Integer workingCount) {
        this.workingCount = workingCount;
    }

    public Integer getStandbyCount() {
        return standbyCount;
    }

    public void setStandbyCount(Integer standbyCount) {
        this.standbyCount = standbyCount;
    }

    public String getQuantitySourceWording() {
        return quantitySourceWording;
    }

    public void setQuantitySourceWording(String quantitySourceWording) {
        this.quantitySourceWording = quantitySourceWording;
    }

    public BigDecimal getClassificationConfidence() {
        return classificationConfidence;
    }

    public String getClassificationEvidence() {
        return classificationEvidence;
    }

    public String getSpecialRequirements() {
        return specialRequirements;
    }

    public SourceReferenceEntity getPrimarySourceReference() {
        return primarySourceReference;
    }
}

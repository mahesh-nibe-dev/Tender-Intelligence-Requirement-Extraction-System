package com.analyzertensor.tis.persistence.entity;

import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.ParameterGroup;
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
import java.util.UUID;

/**
 * Dynamic technical parameter attached to a {@link PumpRequirementEntity}.
 */
@Entity
@Table(
        name = "pump_parameters",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_pump_param_name",
                        columnNames = {"pump_requirement_id", "parameter_group", "parameter_name"}
                )
        }
)
public class PumpParameterEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pump_requirement_id", nullable = false, updatable = false)
    private PumpRequirementEntity pumpRequirement;

    @Enumerated(EnumType.STRING)
    @Column(name = "parameter_group", nullable = false, length = 32)
    private ParameterGroup parameterGroup;

    @Column(name = "parameter_name", nullable = false, length = 128)
    private String parameterName;

    @Column(name = "display_label", nullable = false, length = 256)
    private String displayLabel;

    @Column(name = "effective_value_id")
    private UUID effectiveValueId;

    @Enumerated(EnumType.STRING)
    @Column(name = "extraction_status", nullable = false, length = 32)
    private ExtractionValueStatus extractionStatus;

    protected PumpParameterEntity() {
    }

    public PumpParameterEntity(
            UUID id,
            PumpRequirementEntity pumpRequirement,
            ParameterGroup parameterGroup,
            String parameterName,
            String displayLabel,
            UUID effectiveValueId,
            ExtractionValueStatus extractionStatus) {
        this.id = id;
        this.pumpRequirement = pumpRequirement;
        this.parameterGroup = parameterGroup;
        this.parameterName = parameterName;
        this.displayLabel = displayLabel;
        this.effectiveValueId = effectiveValueId;
        this.extractionStatus = extractionStatus;
    }

    public UUID getId() {
        return id;
    }

    public PumpRequirementEntity getPumpRequirement() {
        return pumpRequirement;
    }

    public ParameterGroup getParameterGroup() {
        return parameterGroup;
    }

    public String getParameterName() {
        return parameterName;
    }

    public String getDisplayLabel() {
        return displayLabel;
    }

    public UUID getEffectiveValueId() {
        return effectiveValueId;
    }

    public void setEffectiveValueId(UUID effectiveValueId) {
        this.effectiveValueId = effectiveValueId;
    }

    public ExtractionValueStatus getExtractionStatus() {
        return extractionStatus;
    }

    public void setExtractionStatus(ExtractionValueStatus extractionStatus) {
        this.extractionStatus = extractionStatus;
    }
}

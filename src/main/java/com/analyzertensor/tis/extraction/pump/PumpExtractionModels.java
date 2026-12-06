package com.analyzertensor.tis.extraction.pump;

import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.ParameterGroup;
import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Internal mutable and immutable models used during pump extraction, correlation, and validation.
 */
public final class PumpExtractionModels {

    private PumpExtractionModels() {
    }

    public record ExtractedParameterObservation(
            ParameterGroup group,
            String canonicalName,
            String displayLabel,
            String rawValue,
            String normalizedValue,
            BigDecimal normalizedNumeric,
            String unitOriginal,
            String unitNormalized,
            ExtractionValueStatus status,
            BigDecimal confidence,
            SourceReferenceEntity sourceReference,
            Short precedenceRank,
            String evidenceText,
            String interpretationNotes,
            boolean unitWarning
    ) {
    }

    public record ExtractedQuantityObservation(
            Integer totalQuantity,
            Integer workingCount,
            Integer standbyCount,
            ExtractionValueStatus status,
            String sourceWording,
            SourceReferenceEntity sourceReference,
            Short precedenceRank,
            BigDecimal confidence,
            String conflictNote
    ) {
    }

    public record PendingWarning(
            WarningSeverity severity,
            WarningType warningType,
            String targetHint,
            String message,
            Map<String, Object> details,
            SourceReferenceEntity primarySource,
            SourceReferenceEntity secondarySource
    ) {
    }

    public static final class PumpCandidateDraft {
        private String pumpName;
        private String pumpTag;
        private PumpCategory pumpCategory;
        private String configuration;
        private BigDecimal classificationConfidence;
        private String classificationEvidence;
        private boolean uncertainClassification;
        private SourceReferenceEntity primarySourceReference;
        private final List<ExtractedQuantityObservation> quantities = new ArrayList<>();
        private final Map<String, List<ExtractedParameterObservation>> parametersByKey = new LinkedHashMap<>();
        private final List<String> specialRequirements = new ArrayList<>();

        public PumpCandidateDraft(
                String pumpName,
                String pumpTag,
                PumpCategory pumpCategory,
                String configuration,
                BigDecimal classificationConfidence,
                String classificationEvidence,
                boolean uncertainClassification,
                SourceReferenceEntity primarySourceReference) {
            this.pumpName = pumpName;
            this.pumpTag = pumpTag;
            this.pumpCategory = pumpCategory;
            this.configuration = configuration;
            this.classificationConfidence = classificationConfidence;
            this.classificationEvidence = classificationEvidence;
            this.uncertainClassification = uncertainClassification;
            this.primarySourceReference = primarySourceReference;
        }

        public String getPumpName() {
            return pumpName;
        }

        public void setPumpName(String pumpName) {
            this.pumpName = pumpName;
        }

        public String getPumpTag() {
            return pumpTag;
        }

        public void setPumpTag(String pumpTag) {
            this.pumpTag = pumpTag;
        }

        public PumpCategory getPumpCategory() {
            return pumpCategory;
        }

        public void setPumpCategory(PumpCategory pumpCategory) {
            this.pumpCategory = pumpCategory;
        }

        public String getConfiguration() {
            return configuration;
        }

        public void setConfiguration(String configuration) {
            this.configuration = configuration;
        }

        public BigDecimal getClassificationConfidence() {
            return classificationConfidence;
        }

        public void setClassificationConfidence(BigDecimal classificationConfidence) {
            this.classificationConfidence = classificationConfidence;
        }

        public String getClassificationEvidence() {
            return classificationEvidence;
        }

        public void setClassificationEvidence(String classificationEvidence) {
            this.classificationEvidence = classificationEvidence;
        }

        public boolean isUncertainClassification() {
            return uncertainClassification;
        }

        public void setUncertainClassification(boolean uncertainClassification) {
            this.uncertainClassification = uncertainClassification;
        }

        public SourceReferenceEntity getPrimarySourceReference() {
            return primarySourceReference;
        }

        public void setPrimarySourceReference(SourceReferenceEntity primarySourceReference) {
            this.primarySourceReference = primarySourceReference;
        }

        public List<ExtractedQuantityObservation> getQuantities() {
            return quantities;
        }

        public Map<String, List<ExtractedParameterObservation>> getParametersByKey() {
            return parametersByKey;
        }

        public List<String> getSpecialRequirements() {
            return specialRequirements;
        }

        public void addParameter(ExtractedParameterObservation obs) {
            String key = obs.group().name() + "::" + obs.canonicalName();
            parametersByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(obs);
        }

        public void addSpecialRequirement(String requirement) {
            if (requirement != null && !requirement.isBlank() && !specialRequirements.contains(requirement)) {
                specialRequirements.add(requirement);
            }
        }
    }
}

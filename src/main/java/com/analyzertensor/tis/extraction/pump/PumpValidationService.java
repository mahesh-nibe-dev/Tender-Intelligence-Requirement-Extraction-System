package com.analyzertensor.tis.extraction.pump;

import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.ParameterGroup;
import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.extraction.pump.PumpExtractionModels.ExtractedParameterObservation;
import com.analyzertensor.tis.extraction.pump.PumpExtractionModels.ExtractedQuantityObservation;
import com.analyzertensor.tis.extraction.pump.PumpExtractionModels.PendingWarning;
import com.analyzertensor.tis.extraction.pump.PumpExtractionModels.PumpCandidateDraft;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * Resolves parameter/quantity conflicts, distinguishes extracted vs missing vs conflicting values,
 * and produces source-traceable validation warnings without discarding evidence.
 */
@Service
public class PumpValidationService {

    private static final BigDecimal LOW_CONFIDENCE_THRESHOLD = new BigDecimal("0.7000");
    private static final BigDecimal NUMERIC_TOLERANCE = new BigDecimal("0.01");

    public ValidatedPumpExtraction validateAndResolve(
            List<PumpCandidateDraft> drafts,
            List<PendingWarning> extractionWarnings,
            boolean hasUsableContent) {
        List<ResolvedPump> resolvedPumps = new ArrayList<>();
        List<ResolvedWarning> warnings = new ArrayList<>();

        for (PendingWarning pw : extractionWarnings) {
            warnings.add(new ResolvedWarning(
                    pw.severity(),
                    pw.warningType(),
                    ExtractedValueTargetType.PUMP_PARAMETER,
                    null,
                    pw.message(),
                    pw.details(),
                    pw.primarySource(),
                    pw.secondarySource()
            ));
        }

        if (!hasUsableContent) {
            warnings.add(new ResolvedWarning(
                    WarningSeverity.WARNING,
                    WarningType.NO_USABLE_CONTENT,
                    null,
                    null,
                    "No usable extracted content is available for pump requirement extraction.",
                    Map.of(),
                    null,
                    null
            ));
            return new ValidatedPumpExtraction(resolvedPumps, warnings);
        }

        for (int idx = 0; idx < drafts.size(); idx++) {
            PumpCandidateDraft draft = drafts.get(idx);
            String pumpCode = String.format("PUMP-%03d", idx + 1);
            resolvedPumps.add(resolvePump(pumpCode, draft, warnings));
        }

        return new ValidatedPumpExtraction(resolvedPumps, warnings);
    }

    private ResolvedPump resolvePump(
            String pumpCode,
            PumpCandidateDraft draft,
            List<ResolvedWarning> warnings) {
        if (draft.getPumpTag() == null || draft.getPumpTag().isBlank()) {
            warnings.add(new ResolvedWarning(
                    WarningSeverity.INFO,
                    WarningType.MISSING_VALUE,
                    ExtractedValueTargetType.PUMP_REQUIREMENT,
                    pumpCode,
                    "Equipment tag is not stated for " + draft.getPumpName() + " (" + pumpCode + ").",
                    Map.of("pump_code", pumpCode, "field", "pump_tag"),
                    draft.getPrimarySourceReference(),
                    null
            ));
        }

        if (draft.isUncertainClassification()) {
            warnings.add(new ResolvedWarning(
                    WarningSeverity.WARNING,
                    WarningType.UNCERTAIN_CLASSIFICATION,
                    ExtractedValueTargetType.PUMP_REQUIREMENT,
                    pumpCode,
                    "Uncertain pump classification for '" + draft.getPumpName() + "' (confidence="
                            + draft.getClassificationConfidence() + "): " + draft.getClassificationEvidence(),
                    Map.of("pump_code", pumpCode, "confidence", draft.getClassificationConfidence()),
                    draft.getPrimarySourceReference(),
                    null
            ));
        }

        QuantityResolution quantityResolution = resolveQuantities(pumpCode, draft, warnings);
        List<ResolvedParameter> resolvedParams = resolveParameters(pumpCode, draft, warnings);

        boolean hasFlow = resolvedParams.stream().anyMatch(p ->
                p.canonicalName().equals("flow_rate") && p.status() == ExtractionValueStatus.EXTRACTED);
        boolean hasHead = resolvedParams.stream().anyMatch(p ->
                p.canonicalName().equals("total_head") && p.status() == ExtractionValueStatus.EXTRACTED);

        if (!hasFlow || !hasHead) {
            List<String> missingHydraulic = new ArrayList<>();
            if (!hasFlow) {
                missingHydraulic.add("flow_rate");
            }
            if (!hasHead) {
                missingHydraulic.add("total_head");
            }
            warnings.add(new ResolvedWarning(
                    WarningSeverity.WARNING,
                    WarningType.MISSING_VALUE,
                    ExtractedValueTargetType.PUMP_REQUIREMENT,
                    pumpCode,
                    "Missing core hydraulic parameter(s) " + missingHydraulic + " for " + draft.getPumpName() + " (" + pumpCode + ").",
                    Map.of("pump_code", pumpCode, "missing_parameters", missingHydraulic),
                    draft.getPrimarySourceReference(),
                    null
            ));
        }

        return new ResolvedPump(
                pumpCode,
                draft.getPumpName(),
                draft.getPumpTag(),
                draft.getPumpCategory(),
                draft.getConfiguration(),
                quantityResolution,
                draft.getClassificationConfidence(),
                draft.getClassificationEvidence(),
                draft.getSpecialRequirements(),
                draft.getPrimarySourceReference(),
                resolvedParams
        );
    }

    private QuantityResolution resolveQuantities(
            String pumpCode,
            PumpCandidateDraft draft,
            List<ResolvedWarning> warnings) {
        List<ExtractedQuantityObservation> obs = draft.getQuantities();
        if (obs.isEmpty()) {
            warnings.add(new ResolvedWarning(
                    WarningSeverity.WARNING,
                    WarningType.MISSING_VALUE,
                    ExtractedValueTargetType.PUMP_QUANTITY,
                    pumpCode,
                    "Pump quantity is NOT_STATED for " + draft.getPumpName() + " (" + pumpCode + ").",
                    Map.of("pump_code", pumpCode),
                    draft.getPrimarySourceReference(),
                    null
            ));
            return new QuantityResolution(
                    null, null, null, ExtractionValueStatus.NOT_STATED, null,
                    List.of(new ResolvedValue(
                            "NOT_STATED", "NOT_STATED", null, null, null,
                            ExtractionValueStatus.NOT_STATED, null, ResolutionState.EFFECTIVE,
                            null, "Quantity was not stated in processed sources.", null, null
                    ))
            );
        }

        boolean internalConflict = obs.stream().anyMatch(q -> q.status() == ExtractionValueStatus.CONFLICTING);
        boolean crossSourceConflict = false;
        ExtractedQuantityObservation first = obs.get(0);
        ExtractedQuantityObservation conflictPeer = null;

        for (int i = 1; i < obs.size(); i++) {
            ExtractedQuantityObservation candidate = obs.get(i);
            if (!quantitiesAgree(first, candidate)) {
                crossSourceConflict = true;
                conflictPeer = candidate;
                break;
            }
        }

        if (internalConflict || crossSourceConflict) {
            List<ResolvedValue> values = new ArrayList<>();
            for (ExtractedQuantityObservation q : obs) {
                values.add(new ResolvedValue(
                        q.sourceWording() != null ? q.sourceWording() : String.valueOf(q.totalQuantity()),
                        q.totalQuantity() != null ? q.totalQuantity().toString() : null,
                        q.totalQuantity() != null ? BigDecimal.valueOf(q.totalQuantity()) : null,
                        "nos",
                        "nos",
                        ExtractionValueStatus.CONFLICTING,
                        q.precedenceRank(),
                        ResolutionState.CONFLICTING,
                        q.confidence(),
                        q.sourceWording(),
                        q.conflictNote() != null ? q.conflictNote() : "Conflicting quantity values across sources.",
                        q.sourceReference()
                ));
            }
            String message = internalConflict && first.conflictNote() != null
                    ? "Conflicting quantity for " + pumpCode + ": " + first.conflictNote()
                    : "Conflicting quantities found across sources for " + draft.getPumpName() + " (" + pumpCode + ").";
            warnings.add(new ResolvedWarning(
                    WarningSeverity.CRITICAL,
                    WarningType.CONFLICTING_QUANTITY,
                    ExtractedValueTargetType.PUMP_QUANTITY,
                    pumpCode,
                    message,
                    Map.of("pump_code", pumpCode),
                    first.sourceReference(),
                    conflictPeer != null ? conflictPeer.sourceReference() : null
            ));
            return new QuantityResolution(
                    first.totalQuantity(),
                    first.workingCount(),
                    first.standbyCount(),
                    ExtractionValueStatus.CONFLICTING,
                    first.sourceWording(),
                    values
            );
        }

        List<ResolvedValue> values = new ArrayList<>();
        for (int i = 0; i < obs.size(); i++) {
            ExtractedQuantityObservation q = obs.get(i);
            values.add(new ResolvedValue(
                    q.sourceWording() != null ? q.sourceWording() : String.valueOf(q.totalQuantity()),
                    q.totalQuantity() != null ? q.totalQuantity().toString() : null,
                    q.totalQuantity() != null ? BigDecimal.valueOf(q.totalQuantity()) : null,
                    "nos",
                    "nos",
                    ExtractionValueStatus.EXTRACTED,
                    q.precedenceRank(),
                    i == 0 ? ResolutionState.EFFECTIVE : ResolutionState.ORIGINAL,
                    q.confidence(),
                    q.sourceWording(),
                    i > 0 ? "Corroborating quantity observation." : null,
                    q.sourceReference()
            ));
        }

        return new QuantityResolution(
                first.totalQuantity(),
                first.workingCount(),
                first.standbyCount(),
                ExtractionValueStatus.EXTRACTED,
                first.sourceWording(),
                values
        );
    }

    private List<ResolvedParameter> resolveParameters(
            String pumpCode,
            PumpCandidateDraft draft,
            List<ResolvedWarning> warnings) {
        List<ResolvedParameter> result = new ArrayList<>();

        for (List<ExtractedParameterObservation> groupObs : draft.getParametersByKey().values()) {
            ExtractedParameterObservation first = groupObs.get(0);

            // Surface per-observation unit, missing, or low-confidence warnings
            for (ExtractedParameterObservation obs : groupObs) {
                if (obs.sourceReference() == null && obs.status() != ExtractionValueStatus.NOT_STATED) {
                    warnings.add(new ResolvedWarning(
                            WarningSeverity.WARNING,
                            WarningType.MISSING_SOURCE_REFERENCE,
                            ExtractedValueTargetType.PUMP_PARAMETER,
                            pumpCode,
                            "Missing source reference for parameter '" + obs.displayLabel() + "' on " + pumpCode + ".",
                            Map.of("pump_code", pumpCode, "parameter", obs.canonicalName()),
                            null,
                            null
                    ));
                }
                if (obs.status() == ExtractionValueStatus.NOT_STATED) {
                    warnings.add(new ResolvedWarning(
                            WarningSeverity.INFO,
                            WarningType.MISSING_VALUE,
                            ExtractedValueTargetType.PUMP_PARAMETER,
                            pumpCode,
                            "Parameter '" + obs.displayLabel() + "' is NOT_STATED for " + pumpCode + ".",
                            Map.of("pump_code", pumpCode, "parameter", obs.canonicalName()),
                            obs.sourceReference(),
                            null
                    ));
                }
                if (obs.unitWarning()) {
                    warnings.add(new ResolvedWarning(
                            WarningSeverity.WARNING,
                            WarningType.UNIT_INCONSISTENCY,
                            ExtractedValueTargetType.PUMP_PARAMETER,
                            pumpCode,
                            "Unsupported or ambiguous unit for '" + obs.displayLabel() + "' on " + pumpCode + ": " + obs.rawValue(),
                            Map.of("pump_code", pumpCode, "parameter", obs.canonicalName(), "raw_value", obs.rawValue()),
                            obs.sourceReference(),
                            null
                    ));
                }
                if (obs.confidence() != null && obs.confidence().compareTo(LOW_CONFIDENCE_THRESHOLD) < 0) {
                    warnings.add(new ResolvedWarning(
                            WarningSeverity.WARNING,
                            WarningType.LOW_CONFIDENCE_EXTRACTION,
                            ExtractedValueTargetType.PUMP_PARAMETER,
                            pumpCode,
                            "Low-confidence extraction (" + obs.confidence() + ") for '" + obs.displayLabel() + "' on " + pumpCode + ".",
                            Map.of("pump_code", pumpCode, "parameter", obs.canonicalName(), "confidence", obs.confidence()),
                            obs.sourceReference(),
                            null
                    ));
                }
            }

            // Check if all observations are NOT_STATED
            List<ExtractedParameterObservation> nonMissing = groupObs.stream()
                    .filter(o -> o.status() != ExtractionValueStatus.NOT_STATED)
                    .toList();

            if (nonMissing.isEmpty()) {
                result.add(new ResolvedParameter(
                        first.group(),
                        first.canonicalName(),
                        first.displayLabel(),
                        ExtractionValueStatus.NOT_STATED,
                        List.of(new ResolvedValue(
                                "NOT_STATED", "NOT_STATED", null, first.unitOriginal(), null,
                                ExtractionValueStatus.NOT_STATED, first.precedenceRank(), ResolutionState.EFFECTIVE,
                                first.confidence(), first.evidenceText(), first.interpretationNotes(), first.sourceReference()
                        ))
                ));
                continue;
            }

            // Detect conflicts among non-missing observations for the same parameter
            ExtractedParameterObservation anchor = nonMissing.get(0);
            ExtractedParameterObservation conflictPeer = null;
            for (int i = 1; i < nonMissing.size(); i++) {
                if (!parametersAgree(anchor, nonMissing.get(i))) {
                    conflictPeer = nonMissing.get(i);
                    break;
                }
            }

            if (conflictPeer != null) {
                List<ResolvedValue> conflictValues = nonMissing.stream()
                        .map(obs -> new ResolvedValue(
                                obs.rawValue(),
                                obs.normalizedValue(),
                                obs.normalizedNumeric(),
                                obs.unitOriginal(),
                                obs.unitNormalized(),
                                ExtractionValueStatus.CONFLICTING,
                                obs.precedenceRank(),
                                ResolutionState.CONFLICTING,
                                obs.confidence(),
                                obs.evidenceText(),
                                "Conflicting specification preserved for review.",
                                obs.sourceReference()
                        ))
                        .toList();
                warnings.add(new ResolvedWarning(
                        WarningSeverity.CRITICAL,
                        WarningType.CONFLICTING_SPECIFICATION,
                        ExtractedValueTargetType.PUMP_PARAMETER,
                        pumpCode,
                        "Conflicting values for '" + anchor.displayLabel() + "' on " + pumpCode
                                + ": '" + anchor.rawValue() + "' vs '" + conflictPeer.rawValue() + "'.",
                        Map.of(
                                "pump_code", pumpCode,
                                "parameter", anchor.canonicalName(),
                                "value_a", anchor.rawValue(),
                                "value_b", conflictPeer.rawValue()
                        ),
                        anchor.sourceReference(),
                        conflictPeer.sourceReference()
                ));
                result.add(new ResolvedParameter(
                        anchor.group(),
                        anchor.canonicalName(),
                        anchor.displayLabel(),
                        ExtractionValueStatus.CONFLICTING,
                        conflictValues
                ));
            } else {
                List<ResolvedValue> values = new ArrayList<>();
                for (int i = 0; i < nonMissing.size(); i++) {
                    ExtractedParameterObservation obs = nonMissing.get(i);
                    values.add(new ResolvedValue(
                            obs.rawValue(),
                            obs.normalizedValue(),
                            obs.normalizedNumeric(),
                            obs.unitOriginal(),
                            obs.unitNormalized(),
                            obs.status(),
                            obs.precedenceRank(),
                            i == 0 ? ResolutionState.EFFECTIVE : ResolutionState.ORIGINAL,
                            obs.confidence(),
                            obs.evidenceText(),
                            i > 0 ? "Corroborating observation across sources." : obs.interpretationNotes(),
                            obs.sourceReference()
                    ));
                }
                result.add(new ResolvedParameter(
                        anchor.group(),
                        anchor.canonicalName(),
                        anchor.displayLabel(),
                        anchor.status(),
                        values
                ));
            }
        }

        return result;
    }

    private boolean quantitiesAgree(ExtractedQuantityObservation a, ExtractedQuantityObservation b) {
        return Objects.equals(a.totalQuantity(), b.totalQuantity())
                && Objects.equals(a.workingCount(), b.workingCount())
                && Objects.equals(a.standbyCount(), b.standbyCount());
    }

    private boolean parametersAgree(ExtractedParameterObservation a, ExtractedParameterObservation b) {
        if (a.normalizedNumeric() != null && b.normalizedNumeric() != null
                && Objects.equals(a.unitNormalized(), b.unitNormalized())) {
            return a.normalizedNumeric().subtract(b.normalizedNumeric()).abs().compareTo(NUMERIC_TOLERANCE) <= 0;
        }
        String na = (a.normalizedValue() != null ? a.normalizedValue() : a.rawValue())
                .toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        String nb = (b.normalizedValue() != null ? b.normalizedValue() : b.rawValue())
                .toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        return na.equals(nb);
    }

    public record ResolvedValue(
            String rawValue,
            String normalizedValue,
            BigDecimal normalizedNumeric,
            String unitOriginal,
            String unitNormalized,
            ExtractionValueStatus status,
            Short precedenceRank,
            ResolutionState resolutionState,
            BigDecimal confidence,
            String evidenceText,
            String interpretationNotes,
            SourceReferenceEntity sourceReference
    ) {
    }

    public record ResolvedParameter(
            ParameterGroup group,
            String canonicalName,
            String displayLabel,
            ExtractionValueStatus status,
            List<ResolvedValue> values
    ) {
    }

    public record QuantityResolution(
            Integer totalQuantity,
            Integer workingCount,
            Integer standbyCount,
            ExtractionValueStatus status,
            String sourceWording,
            List<ResolvedValue> values
    ) {
    }

    public record ResolvedPump(
            String pumpCode,
            String pumpName,
            String pumpTag,
            PumpCategory pumpCategory,
            String configuration,
            QuantityResolution quantity,
            BigDecimal classificationConfidence,
            String classificationEvidence,
            List<String> specialRequirements,
            SourceReferenceEntity primarySourceReference,
            List<ResolvedParameter> parameters
    ) {
    }

    public record ResolvedWarning(
            WarningSeverity severity,
            WarningType warningType,
            ExtractedValueTargetType targetType,
            String pumpCodeHint,
            String message,
            Map<String, Object> details,
            SourceReferenceEntity primarySource,
            SourceReferenceEntity secondarySource
    ) {
    }

    public record ValidatedPumpExtraction(
            List<ResolvedPump> pumps,
            List<ResolvedWarning> warnings
    ) {
    }
}

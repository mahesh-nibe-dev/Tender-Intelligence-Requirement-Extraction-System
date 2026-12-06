package com.analyzertensor.tis.extraction.pump;

import com.analyzertensor.tis.common.enums.EquipmentType;
import com.analyzertensor.tis.common.enums.PumpCategory;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Classifies candidate equipment text/rows as pumps versus non-pump equipment (valves, cranes,
 * blowers, compressors, electrical panels, standalone motors, instruments) and rejects incidental
 * prose mentions of "pump".
 */
@Service
public class EquipmentClassifierService {

    private static final Pattern NON_PUMP_SUBJECT_VALVE = Pattern.compile(
            "\\b(gate|butterfly|check|non[- ]return|nrv|sluice|ball|globe|control|air release|foot|plug|knife gate|relief)\\s+valve(s)?\\b|\\bvalves?\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern NON_PUMP_SUBJECT_BLOWER = Pattern.compile(
            "\\b(air|roots|centrifugal|rotary)?\\s*blower(s)?\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern NON_PUMP_SUBJECT_COMPRESSOR = Pattern.compile(
            "\\b(air|gas|screw|reciprocating)?\\s*compressor(s)?\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern NON_PUMP_SUBJECT_CRANE = Pattern.compile(
            "\\b(eot|gantry|overhead|jib)?\\s*(crane|hoist|chain pulley block)(s)?\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern NON_PUMP_SUBJECT_PANEL = Pattern.compile(
            "\\b(mcc|vfd|plc|control|starter|distribution|lt|ht|switchgear)\\s+(panel|board|cabinet)(s)?\\b|\\bswitchgear\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern NON_PUMP_SUBJECT_INSTRUMENT = Pattern.compile(
            "\\b(flow\\s*meter|pressure\\s*gauge|level\\s*(transmitter|switch|indicator)|transmitter|analyzer|flow\\s*switch)\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern NON_PUMP_STANDALONE_MOTOR = Pattern.compile(
            "\\b(spare|standalone|electric|induction)?\\s*motor(s)?\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern INCIDENTAL_PROSE_PATTERN = Pattern.compile(
            "\\b(pump\\s+(house|room|station|sump|pit|foundation|pad|suction header|discharge header|line|manifold|bay))\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern EXPLICIT_PUMP_PHRASE = Pattern.compile(
            "\\b([a-z0-9/-]+\\s+){0,3}pump(s|\\s*set(s)?)?\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern HYDRAULIC_EVIDENCE = Pattern.compile(
            "\\b(flow|discharge|capacity|tdh|total head|head|npshr|npsha|impeller|casing|suction|duty|standby|m3/h|l/s|lps|gpm|rpm|kw|hp)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern PUMP_TAG_PATTERN = Pattern.compile(
            "\\b(?!(?:SS|CF|DN|PN|IP|IE|IS|BS|API|ASME|ASTM|ISO|VFD|MCC|PLC|DOL|KW|HP|HZ|RPM|TDH|NPSH|BHP|MLD|GPM|LPM|LPS)[-_]?\\d)([A-Z]{1,5}[-_]\\d{1,4}[A-Z/]{0,4}|[A-Z]{1,4}P[-_]?\\d{1,4}[A-Z/]{0,4})\\b"
    );

    public ClassificationResult classify(String subjectText, String contextText) {
        String subject = subjectText == null ? "" : subjectText.trim();
        String context = contextText == null ? "" : contextText.trim();
        String combined = (subject + " " + context).trim();

        if (combined.isBlank()) {
            return new ClassificationResult(
                    EquipmentType.UNKNOWN,
                    PumpCategory.UNCLASSIFIED,
                    BigDecimal.ZERO,
                    true,
                    "Empty equipment text"
            );
        }

        // Check explicit non-pump subjects first when subject itself names another equipment type.
        EquipmentType nonPumpSubject = detectNonPumpSubject(subject);
        if (nonPumpSubject != EquipmentType.UNKNOWN) {
            return new ClassificationResult(
                    nonPumpSubject,
                    PumpCategory.UNCLASSIFIED,
                    new BigDecimal("0.9200"),
                    false,
                    "Classified as non-pump equipment from subject: " + nonPumpSubject
            );
        }

        // Check incidental mentions (e.g. "Crane in pump house", "Lighting in pump room")
        if (INCIDENTAL_PROSE_PATTERN.matcher(subject).find() && !hasStrongPumpIdentity(subject)) {
            EquipmentType contextNonPump = detectNonPumpSubject(combined);
            EquipmentType resolved = contextNonPump != EquipmentType.UNKNOWN ? contextNonPump : EquipmentType.OTHER_NON_PUMP;
            return new ClassificationResult(
                    resolved,
                    PumpCategory.UNCLASSIFIED,
                    new BigDecimal("0.8500"),
                    false,
                    "Incidental facility reference to pump house/room/header without pump equipment specification"
            );
        }

        boolean mentionsPumpWord = combined.toLowerCase(Locale.ROOT).contains("pump");
        boolean strongPumpPhrase = hasStrongPumpIdentity(subject) || hasStrongPumpIdentity(combined);
        boolean hasPumpTag = PUMP_TAG_PATTERN.matcher(combined).find();
        boolean hasHydraulicCues = HYDRAULIC_EVIDENCE.matcher(combined).find();

        if (!mentionsPumpWord && !hasPumpTag) {
            return new ClassificationResult(
                    EquipmentType.UNKNOWN,
                    PumpCategory.UNCLASSIFIED,
                    new BigDecimal("0.1000"),
                    true,
                    "No pump terminology or pump tag present"
            );
        }

        // Guard against generic sentences that merely contain the word "pump" (e.g., "Contractor shall test all pumps before dispatch" or facility prose).
        double score = 0.0;
        List<String> evidenceReasons = new java.util.ArrayList<>();

        if (hasStrongPumpIdentity(subject)) {
            score += 0.55;
            evidenceReasons.add("subject matches pump type/service phrasing");
        } else if (strongPumpPhrase) {
            score += 0.35;
            evidenceReasons.add("context matches pump terminology");
        }

        if (hasPumpTag) {
            score += 0.25;
            evidenceReasons.add("pump tag pattern detected");
        }

        if (hasHydraulicCues) {
            score += 0.25;
            evidenceReasons.add("hydraulic/duty parameters present");
        }

        if (INCIDENTAL_PROSE_PATTERN.matcher(combined).find() && !hasHydraulicCues && !hasPumpTag) {
            score -= 0.45;
            evidenceReasons.add("incidental pump-room/piping mention penalty");
        }

        // Reject standalone non-pump sentences that mention "pump" passively without duty specs or tag.
        if (detectNonPumpSubject(combined) != EquipmentType.UNKNOWN && !hasStrongPumpIdentity(subject)) {
            score -= 0.40;
        }

        double clamped = Math.max(0.0, Math.min(0.99, score));
        BigDecimal confidence = BigDecimal.valueOf(clamped).setScale(4, RoundingMode.HALF_UP);

        if (clamped < 0.45) {
            return new ClassificationResult(
                    EquipmentType.OTHER_NON_PUMP,
                    PumpCategory.UNCLASSIFIED,
                    confidence,
                    true,
                    "Low pump evidence (" + String.join(", ", evidenceReasons) + "); treated as non-pump/incidental mention"
            );
        }

        PumpCategory category = inferPumpCategory(combined);
        boolean uncertain = clamped < 0.65;
        return new ClassificationResult(
                EquipmentType.PUMP,
                category,
                confidence,
                uncertain,
                String.join("; ", evidenceReasons)
        );
    }

    private EquipmentType detectNonPumpSubject(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        boolean hasPumpNoun = hasStrongPumpIdentity(text);
        if (NON_PUMP_SUBJECT_VALVE.matcher(lower).find() && !hasPumpNoun) {
            return EquipmentType.VALVE;
        }
        if (NON_PUMP_SUBJECT_CRANE.matcher(lower).find() && !hasPumpNoun) {
            return EquipmentType.CRANE_HOIST;
        }
        if (NON_PUMP_SUBJECT_BLOWER.matcher(lower).find() && !hasPumpNoun) {
            return EquipmentType.BLOWER;
        }
        if (NON_PUMP_SUBJECT_COMPRESSOR.matcher(lower).find() && !hasPumpNoun) {
            return EquipmentType.COMPRESSOR;
        }
        if (NON_PUMP_SUBJECT_PANEL.matcher(lower).find() && !hasPumpNoun) {
            return EquipmentType.ELECTRICAL_PANEL;
        }
        if (NON_PUMP_SUBJECT_INSTRUMENT.matcher(lower).find() && !hasPumpNoun) {
            return EquipmentType.INSTRUMENT;
        }
        if (NON_PUMP_STANDALONE_MOTOR.matcher(lower).find() && !lower.contains("pump")) {
            return EquipmentType.MOTOR_STANDALONE;
        }
        return EquipmentType.UNKNOWN;
    }

    private boolean hasStrongPumpIdentity(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (INCIDENTAL_PROSE_PATTERN.matcher(lower).find()
                && !lower.matches(".*\\b(centrifugal|submersible|vertical turbine|dosing|metering|fire|jockey|sludge|sewage|booster|transfer|dewatering|raw water|clear water|backwash|positive displacement|monoblock|multistage)\\s+pump.*")) {
            return false;
        }
        Matcher m = EXPLICIT_PUMP_PHRASE.matcher(lower);
        while (m.find()) {
            String phrase = m.group().trim();
            if (!phrase.startsWith("pump house")
                    && !phrase.startsWith("pump room")
                    && !phrase.startsWith("pump station")
                    && !phrase.startsWith("the pump")
                    && !phrase.startsWith("all pump")
                    && !phrase.startsWith("near pump")) {
                return true;
            }
        }
        return false;
    }

    public PumpCategory inferPumpCategory(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("fire") || lower.contains("jockey")) {
            return PumpCategory.FIRE_FIGHTING;
        }
        if (lower.contains("submersible")) {
            return PumpCategory.SUBMERSIBLE;
        }
        if (lower.contains("vertical turbine") || lower.contains("vt pump")) {
            return PumpCategory.VERTICAL_TURBINE;
        }
        if (lower.contains("dosing") || lower.contains("metering") || lower.contains("diaphragm")) {
            return PumpCategory.DOSING_METERING;
        }
        if (lower.contains("sludge") || lower.contains("sewage") || lower.contains("mud") || lower.contains("dewatering")) {
            return PumpCategory.SLUDGE_SEWAGE;
        }
        if (lower.contains("positive displacement") || lower.contains("gear pump") || lower.contains("screw pump") || lower.contains("plunger")) {
            return PumpCategory.POSITIVE_DISPLACEMENT;
        }
        if (lower.contains("centrifugal") || lower.contains("split case") || lower.contains("end suction") || lower.contains("multistage")) {
            return PumpCategory.CENTRIFUGAL;
        }
        if (lower.contains("booster") || lower.contains("transfer")) {
            return PumpCategory.BOOSTER_TRANSFER;
        }
        if (lower.contains("horizontal")) {
            return PumpCategory.CENTRIFUGAL;
        }
        if (lower.contains("pump")) {
            return PumpCategory.PROCESS_GENERAL;
        }
        return PumpCategory.UNCLASSIFIED;
    }

    public record ClassificationResult(
            EquipmentType equipmentType,
            PumpCategory pumpCategory,
            BigDecimal confidence,
            boolean uncertain,
            String evidence
    ) {
    }
}

package com.analyzertensor.tis.normalization;

import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Safely parses and normalizes technical parameter values and physical units while always
 * preserving original extracted text and refusing speculative conversions.
 */
@Service
public class UnitNormalizationService {

    private static final Set<String> MISSING_TOKENS = Set.of(
            "", "-", "--", "---", "n/a", "na", "nil", "none", "not stated", "not_stated",
            "tbd", "tbc", "to be confirmed", "to be decided", "not applicable"
    );

    private static final Pattern NUMBER_AND_UNIT = Pattern.compile(
            "^\\s*([+-]?\\d+(?:,\\d{3})*(?:\\.\\d+)?)\\s*(.*)$"
    );

    private static final Pattern RANGE_PATTERN = Pattern.compile(
            "^\\s*\\d+(?:\\.\\d+)?\\s*(?:-|to|–)\\s*\\d+(?:\\.\\d+)?\\b.*$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Map<String, UnitConversion> FLOW_UNITS = Map.ofEntries(
            Map.entry("m3/h", new UnitConversion("m3/h", BigDecimal.ONE)),
            Map.entry("m³/h", new UnitConversion("m3/h", BigDecimal.ONE)),
            Map.entry("m3/hr", new UnitConversion("m3/h", BigDecimal.ONE)),
            Map.entry("m³/hr", new UnitConversion("m3/h", BigDecimal.ONE)),
            Map.entry("cum/hr", new UnitConversion("m3/h", BigDecimal.ONE)),
            Map.entry("cum/h", new UnitConversion("m3/h", BigDecimal.ONE)),
            Map.entry("cmh", new UnitConversion("m3/h", BigDecimal.ONE)),
            Map.entry("l/s", new UnitConversion("m3/h", new BigDecimal("3.6"))),
            Map.entry("lps", new UnitConversion("m3/h", new BigDecimal("3.6"))),
            Map.entry("lit/s", new UnitConversion("m3/h", new BigDecimal("3.6"))),
            Map.entry("lit/sec", new UnitConversion("m3/h", new BigDecimal("3.6"))),
            Map.entry("l/sec", new UnitConversion("m3/h", new BigDecimal("3.6"))),
            Map.entry("lpm", new UnitConversion("m3/h", new BigDecimal("0.06"))),
            Map.entry("l/min", new UnitConversion("m3/h", new BigDecimal("0.06"))),
            Map.entry("lit/min", new UnitConversion("m3/h", new BigDecimal("0.06"))),
            Map.entry("gpm", new UnitConversion("m3/h", new BigDecimal("0.227125"))),
            Map.entry("usgpm", new UnitConversion("m3/h", new BigDecimal("0.227125"))),
            Map.entry("mld", new UnitConversion("m3/h", new BigDecimal("41.666667")))
    );

    private static final Map<String, UnitConversion> HEAD_UNITS = Map.ofEntries(
            Map.entry("m", new UnitConversion("m", BigDecimal.ONE)),
            Map.entry("mtr", new UnitConversion("m", BigDecimal.ONE)),
            Map.entry("mtrs", new UnitConversion("m", BigDecimal.ONE)),
            Map.entry("meter", new UnitConversion("m", BigDecimal.ONE)),
            Map.entry("meters", new UnitConversion("m", BigDecimal.ONE)),
            Map.entry("metre", new UnitConversion("m", BigDecimal.ONE)),
            Map.entry("metres", new UnitConversion("m", BigDecimal.ONE)),
            Map.entry("mwc", new UnitConversion("m", BigDecimal.ONE)),
            Map.entry("mlc", new UnitConversion("m", BigDecimal.ONE)),
            Map.entry("ft", new UnitConversion("m", new BigDecimal("0.3048"))),
            Map.entry("feet", new UnitConversion("m", new BigDecimal("0.3048"))),
            Map.entry("cm", new UnitConversion("m", new BigDecimal("0.01"))),
            Map.entry("mm", new UnitConversion("m", new BigDecimal("0.001")))
    );

    private static final Map<String, UnitConversion> POWER_UNITS = Map.ofEntries(
            Map.entry("kw", new UnitConversion("kW", BigDecimal.ONE)),
            Map.entry("mw", new UnitConversion("kW", new BigDecimal("1000"))),
            Map.entry("w", new UnitConversion("kW", new BigDecimal("0.001"))),
            Map.entry("hp", new UnitConversion("kW", new BigDecimal("0.7457"))),
            Map.entry("bhp", new UnitConversion("kW", new BigDecimal("0.7457")))
    );

    private static final Map<String, UnitConversion> PRESSURE_UNITS = Map.ofEntries(
            Map.entry("bar", new UnitConversion("bar", BigDecimal.ONE)),
            Map.entry("barg", new UnitConversion("bar", BigDecimal.ONE)),
            Map.entry("bara", new UnitConversion("bar", BigDecimal.ONE)),
            Map.entry("kpa", new UnitConversion("bar", new BigDecimal("0.01"))),
            Map.entry("mpa", new UnitConversion("bar", new BigDecimal("10"))),
            Map.entry("kg/cm2", new UnitConversion("bar", new BigDecimal("0.980665"))),
            Map.entry("kg/cm²", new UnitConversion("bar", new BigDecimal("0.980665"))),
            Map.entry("psi", new UnitConversion("bar", new BigDecimal("0.068948")))
    );

    private static final Map<String, UnitConversion> SPEED_UNITS = Map.of(
            "rpm", new UnitConversion("rpm", BigDecimal.ONE),
            "r.p.m", new UnitConversion("rpm", BigDecimal.ONE),
            "r.p.m.", new UnitConversion("rpm", BigDecimal.ONE)
    );

    private static final Map<String, UnitConversion> VOLTAGE_UNITS = Map.of(
            "v", new UnitConversion("V", BigDecimal.ONE),
            "volt", new UnitConversion("V", BigDecimal.ONE),
            "volts", new UnitConversion("V", BigDecimal.ONE),
            "vac", new UnitConversion("V", BigDecimal.ONE),
            "kv", new UnitConversion("V", new BigDecimal("1000"))
    );

    private static final Map<String, UnitConversion> FREQUENCY_UNITS = Map.of(
            "hz", new UnitConversion("Hz", BigDecimal.ONE),
            "hertz", new UnitConversion("Hz", BigDecimal.ONE)
    );

    private static final Map<String, UnitConversion> PERCENT_UNITS = Map.of(
            "%", new UnitConversion("%", BigDecimal.ONE),
            "percent", new UnitConversion("%", BigDecimal.ONE)
    );

    public NormalizedParameterValue normalize(String canonicalKey, String rawValueText, String explicitUnit) {
        String rawTrimmed = rawValueText == null ? "" : rawValueText.trim();
        String lower = rawTrimmed.toLowerCase(Locale.ROOT);
        if (MISSING_TOKENS.contains(lower)) {
            return new NormalizedParameterValue(
                    "NOT_STATED",
                    "NOT_STATED",
                    null,
                    cleanUnit(explicitUnit),
                    null,
                    ExtractionValueStatus.NOT_STATED,
                    false,
                    "Parameter value was not stated in source."
            );
        }

        if (RANGE_PATTERN.matcher(rawTrimmed).matches()) {
            return new NormalizedParameterValue(
                    rawTrimmed,
                    rawTrimmed,
                    null,
                    cleanUnit(explicitUnit),
                    null,
                    ExtractionValueStatus.EXTRACTED,
                    false,
                    "Range expression preserved without single-scalar conversion."
            );
        }

        Matcher matcher = NUMBER_AND_UNIT.matcher(rawTrimmed);
        if (!matcher.matches()) {
            return new NormalizedParameterValue(
                    rawTrimmed,
                    rawTrimmed,
                    null,
                    cleanUnit(explicitUnit),
                    cleanUnit(explicitUnit),
                    ExtractionValueStatus.EXTRACTED,
                    false,
                    null
            );
        }

        String numberStr = matcher.group(1).replace(",", "");
        BigDecimal numeric;
        try {
            numeric = new BigDecimal(numberStr);
        } catch (NumberFormatException ex) {
            return new NormalizedParameterValue(
                    rawTrimmed,
                    rawTrimmed,
                    null,
                    cleanUnit(explicitUnit),
                    null,
                    ExtractionValueStatus.AMBIGUOUS,
                    false,
                    "Unable to parse numeric magnitude safely."
            );
        }

        String trailing = matcher.group(2).trim();
        String originalUnit = !trailing.isEmpty() ? trailing : cleanUnit(explicitUnit);
        if (originalUnit != null && originalUnit.length() > 64) {
            return new NormalizedParameterValue(
                    rawTrimmed,
                    rawTrimmed,
                    null,
                    null,
                    null,
                    ExtractionValueStatus.EXTRACTED,
                    false,
                    "Descriptive trailing text preserved as raw value."
            );
        }

        if (originalUnit == null || originalUnit.isBlank()) {
            return new NormalizedParameterValue(
                    rawTrimmed,
                    numeric.stripTrailingZeros().toPlainString(),
                    numeric,
                    null,
                    null,
                    ExtractionValueStatus.EXTRACTED,
                    false,
                    null
            );
        }

        return convertByCanonicalKey(canonicalKey, rawTrimmed, numeric, originalUnit);
    }

    private NormalizedParameterValue convertByCanonicalKey(
            String key,
            String rawTrimmed,
            BigDecimal numeric,
            String originalUnit) {
        String unitKey = originalUnit.toLowerCase(Locale.ROOT)
                .replace("deg.c", "deg c")
                .replaceAll("\\s+", " ")
                .trim();

        if ("operating_temperature".equals(key)) {
            return convertTemperature(rawTrimmed, numeric, originalUnit, unitKey);
        }

        Map<String, UnitConversion> table = switch (key) {
            case "flow_rate" -> FLOW_UNITS;
            case "total_head", "discharge_head", "suction_head", "suction_lift", "shutoff_head", "npsha", "npshr" ->
                    HEAD_UNITS;
            case "motor_power" -> POWER_UNITS;
            case "operating_pressure" -> PRESSURE_UNITS;
            case "speed" -> SPEED_UNITS;
            case "voltage" -> VOLTAGE_UNITS;
            case "frequency" -> FREQUENCY_UNITS;
            case "efficiency", "pump_efficiency", "motor_efficiency" -> PERCENT_UNITS;
            default -> null;
        };

        if (table == null) {
            return new NormalizedParameterValue(
                    rawTrimmed,
                    numeric.stripTrailingZeros().toPlainString() + " " + originalUnit,
                    numeric,
                    originalUnit,
                    originalUnit,
                    ExtractionValueStatus.EXTRACTED,
                    false,
                    null
            );
        }

        UnitConversion conv = table.get(unitKey);
        if (conv == null) {
            return new NormalizedParameterValue(
                    rawTrimmed,
                    rawTrimmed,
                    null,
                    originalUnit,
                    null,
                    ExtractionValueStatus.EXTRACTED,
                    true,
                    "Unsupported or non-convertible unit '" + originalUnit + "' for parameter '" + key + "'."
            );
        }

        BigDecimal converted = numeric.multiply(conv.multiplier(), MathContext.DECIMAL64)
                .setScale(4, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        return new NormalizedParameterValue(
                rawTrimmed,
                converted.toPlainString() + " " + conv.canonicalUnit(),
                converted,
                originalUnit,
                conv.canonicalUnit(),
                ExtractionValueStatus.EXTRACTED,
                false,
                null
        );
    }

    private NormalizedParameterValue convertTemperature(
            String rawTrimmed,
            BigDecimal numeric,
            String originalUnit,
            String unitKey) {
        if (unitKey.equals("c") || unitKey.equals("°c") || unitKey.equals("deg c") || unitKey.equals("celsius")) {
            BigDecimal val = numeric.stripTrailingZeros();
            return new NormalizedParameterValue(
                    rawTrimmed,
                    val.toPlainString() + " °C",
                    val,
                    originalUnit,
                    "°C",
                    ExtractionValueStatus.EXTRACTED,
                    false,
                    null
            );
        }
        if (unitKey.equals("f") || unitKey.equals("°f") || unitKey.equals("deg f") || unitKey.equals("fahrenheit")) {
            BigDecimal celsius = numeric.subtract(new BigDecimal("32"))
                    .multiply(new BigDecimal("5"))
                    .divide(new BigDecimal("9"), 4, RoundingMode.HALF_UP)
                    .stripTrailingZeros();
            return new NormalizedParameterValue(
                    rawTrimmed,
                    celsius.toPlainString() + " °C",
                    celsius,
                    originalUnit,
                    "°C",
                    ExtractionValueStatus.EXTRACTED,
                    false,
                    null
            );
        }
        return new NormalizedParameterValue(
                rawTrimmed,
                rawTrimmed,
                null,
                originalUnit,
                null,
                ExtractionValueStatus.EXTRACTED,
                true,
                "Unsupported temperature unit '" + originalUnit + "'."
        );
    }

    private String cleanUnit(String unit) {
        if (unit == null) {
            return null;
        }
        String trimmed = unit.trim();
        return trimmed.isEmpty() || "-".equals(trimmed) ? null : trimmed;
    }

    private record UnitConversion(String canonicalUnit, BigDecimal multiplier) {
    }

    public record NormalizedParameterValue(
            String rawValue,
            String normalizedValue,
            BigDecimal normalizedNumeric,
            String unitOriginal,
            String unitNormalized,
            ExtractionValueStatus status,
            boolean unitWarning,
            String interpretationNotes
    ) {
    }
}

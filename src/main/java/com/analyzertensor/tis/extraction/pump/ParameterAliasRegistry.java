package com.analyzertensor.tis.extraction.pump;

import com.analyzertensor.tis.common.enums.ParameterGroup;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Resolves heterogeneous tender parameter labels and synonyms into canonical parameter keys
 * while preserving original display labels and supporting open-ended custom parameters.
 */
@Component
public class ParameterAliasRegistry {

    private static final Map<String, CanonicalParameter> EXACT_ALIASES = buildAliases();

    public CanonicalParameter resolve(String rawLabel) {
        if (rawLabel == null || rawLabel.isBlank()) {
            return new CanonicalParameter(ParameterGroup.ADDITIONAL, "unspecified_parameter", "Unspecified");
        }
        String cleaned = rawLabel.replaceAll("\\s+", " ").trim();
        String normalizedKey = normalizeForLookup(cleaned);

        CanonicalParameter exact = EXACT_ALIASES.get(normalizedKey);
        if (exact != null) {
            return new CanonicalParameter(exact.group(), exact.canonicalName(), cleaned);
        }

        // Substring / fuzzy semantic fallback for common compound labels (e.g., "Rated Flow Capacity (Q)")
        if (containsAny(normalizedKey, "flow rate", "rated flow", "design flow", "capacity", "discharge")) {
            if (!normalizedKey.contains("head") && !normalizedKey.contains("size") && !normalizedKey.contains("diameter")) {
                return new CanonicalParameter(ParameterGroup.HYDRAULIC, "flow_rate", cleaned);
            }
        }
        if (containsAny(normalizedKey, "total dynamic head", "total head", "rated head", "tdh")) {
            return new CanonicalParameter(ParameterGroup.HYDRAULIC, "total_head", cleaned);
        }
        if (containsAny(normalizedKey, "discharge head", "delivery head")) {
            return new CanonicalParameter(ParameterGroup.HYDRAULIC, "discharge_head", cleaned);
        }
        if (containsAny(normalizedKey, "suction head", "suction lift")) {
            return new CanonicalParameter(ParameterGroup.HYDRAULIC, "suction_head", cleaned);
        }
        if (normalizedKey.contains("npsha")) {
            return new CanonicalParameter(ParameterGroup.HYDRAULIC, "npsha", cleaned);
        }
        if (normalizedKey.contains("npshr") || normalizedKey.contains("npsh required")) {
            return new CanonicalParameter(ParameterGroup.HYDRAULIC, "npshr", cleaned);
        }
        if (containsAny(normalizedKey, "motor power", "motor rating", "driver rating", "power rating", "rated power", "bhp")) {
            return new CanonicalParameter(ParameterGroup.ELECTRICAL, "motor_power", cleaned);
        }
        if (containsAny(normalizedKey, "voltage", "power supply")) {
            return new CanonicalParameter(ParameterGroup.ELECTRICAL, "voltage", cleaned);
        }
        if (containsAny(normalizedKey, "frequency")) {
            return new CanonicalParameter(ParameterGroup.ELECTRICAL, "frequency", cleaned);
        }
        if (containsAny(normalizedKey, "phase")) {
            return new CanonicalParameter(ParameterGroup.ELECTRICAL, "phase", cleaned);
        }
        if (containsAny(normalizedKey, "speed", "rpm")) {
            return new CanonicalParameter(ParameterGroup.MECHANICAL, "speed", cleaned);
        }
        if (containsAny(normalizedKey, "casing material", "casing moc", "volute material")) {
            return new CanonicalParameter(ParameterGroup.MECHANICAL, "casing_material", cleaned);
        }
        if (containsAny(normalizedKey, "impeller material", "impeller moc")) {
            return new CanonicalParameter(ParameterGroup.MECHANICAL, "impeller_material", cleaned);
        }
        if (containsAny(normalizedKey, "shaft material", "shaft moc")) {
            return new CanonicalParameter(ParameterGroup.MECHANICAL, "shaft_material", cleaned);
        }
        if (containsAny(normalizedKey, "material of construction", "moc")) {
            return new CanonicalParameter(ParameterGroup.MECHANICAL, "material_of_construction", cleaned);
        }
        if (containsAny(normalizedKey, "seal type", "mechanical seal", "sealing")) {
            return new CanonicalParameter(ParameterGroup.MECHANICAL, "seal_type", cleaned);
        }
        if (containsAny(normalizedKey, "efficiency")) {
            return new CanonicalParameter(ParameterGroup.HYDRAULIC, "efficiency", cleaned);
        }
        if (containsAny(normalizedKey, "temperature")) {
            return new CanonicalParameter(ParameterGroup.HYDRAULIC, "operating_temperature", cleaned);
        }
        if (containsAny(normalizedKey, "pressure")) {
            return new CanonicalParameter(ParameterGroup.HYDRAULIC, "operating_pressure", cleaned);
        }

        String snake = toSnakeCase(cleaned);
        return new CanonicalParameter(ParameterGroup.ADDITIONAL, snake, cleaned);
    }

    public boolean isKnownParameterLabel(String rawLabel) {
        if (rawLabel == null || rawLabel.isBlank()) {
            return false;
        }
        CanonicalParameter resolved = resolve(rawLabel);
        return resolved.group() != ParameterGroup.ADDITIONAL;
    }

    private String normalizeForLookup(String input) {
        return input.toLowerCase(Locale.ROOT)
                .replaceAll("\\([^)]*\\)", " ")
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String toSnakeCase(String input) {
        String s = input.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        if (s.isEmpty()) {
            return "custom_parameter";
        }
        return s.length() > 120 ? s.substring(0, 120) : s;
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, CanonicalParameter> buildAliases() {
        Map<String, CanonicalParameter> m = new LinkedHashMap<>();
        register(m, ParameterGroup.IDENTIFICATION, "fluid_handled", "fluid", "liquid", "liquid handled", "pumped medium", "medium");
        register(m, ParameterGroup.IDENTIFICATION, "configuration", "configuration", "pump configuration", "arrangement", "type");
        register(m, ParameterGroup.HYDRAULIC, "flow_rate", "flow", "flow rate", "rated flow", "capacity", "rated capacity", "discharge", "rated discharge", "design flow", "nominal flow");
        register(m, ParameterGroup.HYDRAULIC, "total_head", "head", "total head", "total dynamic head", "tdh", "rated head", "differential head");
        register(m, ParameterGroup.HYDRAULIC, "discharge_head", "discharge head", "delivery head");
        register(m, ParameterGroup.HYDRAULIC, "suction_head", "suction head", "suction lift", "suction conditions");
        register(m, ParameterGroup.HYDRAULIC, "npsha", "npsha", "npsh available");
        register(m, ParameterGroup.HYDRAULIC, "npshr", "npshr", "npsh required");
        register(m, ParameterGroup.HYDRAULIC, "efficiency", "efficiency", "pump efficiency", "hydraulic efficiency");
        register(m, ParameterGroup.HYDRAULIC, "operating_temperature", "temperature", "operating temperature", "liquid temperature", "design temperature");
        register(m, ParameterGroup.HYDRAULIC, "operating_pressure", "pressure", "operating pressure", "design pressure", "working pressure", "shutoff head");
        register(m, ParameterGroup.MECHANICAL, "speed", "speed", "rpm", "rated speed", "pump speed");
        register(m, ParameterGroup.MECHANICAL, "installation_type", "installation", "installation type", "mounting");
        register(m, ParameterGroup.MECHANICAL, "material_of_construction", "moc", "material of construction", "material", "materials");
        register(m, ParameterGroup.MECHANICAL, "casing_material", "casing", "casing material");
        register(m, ParameterGroup.MECHANICAL, "impeller_material", "impeller", "impeller material");
        register(m, ParameterGroup.MECHANICAL, "shaft_material", "shaft", "shaft material");
        register(m, ParameterGroup.MECHANICAL, "seal_type", "seal", "seal type", "sealing arrangement", "mechanical seal");
        register(m, ParameterGroup.MECHANICAL, "bearing_type", "bearing", "bearings", "bearing type");
        register(m, ParameterGroup.ELECTRICAL, "motor_power", "motor power", "motor rating", "power rating", "driver power", "rated power", "kw", "bhp", "hp");
        register(m, ParameterGroup.ELECTRICAL, "voltage", "voltage", "rated voltage", "supply voltage", "power supply");
        register(m, ParameterGroup.ELECTRICAL, "frequency", "frequency", "supply frequency");
        register(m, ParameterGroup.ELECTRICAL, "phase", "phase", "phases");
        register(m, ParameterGroup.ELECTRICAL, "protection_rating", "protection", "protection rating", "ip rating", "enclosure");
        register(m, ParameterGroup.ELECTRICAL, "insulation_class", "insulation", "insulation class");
        register(m, ParameterGroup.ELECTRICAL, "starting_arrangement", "starting", "starter", "starting arrangement", "starting method");
        register(m, ParameterGroup.ADDITIONAL, "applicable_standards", "standards", "applicable standards", "codes");
        register(m, ParameterGroup.ADDITIONAL, "testing_requirements", "testing", "testing requirements", "inspection and testing");
        return m;
    }

    private static void register(
            Map<String, CanonicalParameter> map,
            ParameterGroup group,
            String canonicalName,
            String... aliases) {
        for (String alias : aliases) {
            map.put(alias, new CanonicalParameter(group, canonicalName, alias));
        }
    }

    public record CanonicalParameter(
            ParameterGroup group,
            String canonicalName,
            String displayLabel
    ) {
    }
}

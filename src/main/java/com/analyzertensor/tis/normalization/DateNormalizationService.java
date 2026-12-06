package com.analyzertensor.tis.normalization;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Parses heterogeneous bid schedule dates/times and duration phrases, preserving
 * explicit timezone offsets without fabricating missing time or timezone information.
 */
@Service
public class DateNormalizationService {

    private static final Pattern ISO_OFFSET_PATTERN = Pattern.compile(
            "(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(?::\\d{2})?(?:Z|[+-]\\d{2}:\\d{2}))"
    );

    private static final Pattern DATE_AND_TIME_PATTERN = Pattern.compile(
            "(\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}|\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}|"
                    + "\\d{1,2}[-\\s]+[A-Za-z]{3,9}[-\\s,]+\\d{2,4}|[A-Za-z]{3,9}\\s+\\d{1,2},?\\s+\\d{4})"
                    + "(?:\\s*(?:at|on|,|\\s)\\s*(\\d{1,2}[:.]\\d{2}(?:\\s*(?:AM|PM|hrs?|hours?))?))?"
                    + "(?:\\s*(IST|UTC|GMT|EST|PST|CET|[+-]\\d{2}:\\d{2}))?",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern DURATION_PATTERN = Pattern.compile(
            "\\b(\\d{1,4})\\s*(days?|calendar\\s+days?|working\\s+days?|months?|financial\\s+years?|years?|yrs?)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final List<DateTimeFormatter> DATE_FORMATTERS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("yyyy/M/d"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("d-M-yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ofPattern("dd.MM.yyyy"),
            DateTimeFormatter.ofPattern("d.M.yyyy"),
            DateTimeFormatter.ofPattern("dd-MM-yy"),
            DateTimeFormatter.ofPattern("dd/MM/yy"),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMM yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMM-yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMMM yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMMM-yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMM d, yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMM d yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMMM d, yyyy").toFormatter(Locale.ENGLISH)
    );

    private static final List<DateTimeFormatter> TIME_FORMATTERS = List.of(
            DateTimeFormatter.ofPattern("H:mm"),
            DateTimeFormatter.ofPattern("HH:mm"),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("h:mm a").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("h:mma").toFormatter(Locale.ENGLISH)
    );

    public DateInterpretation parseDate(String text) {
        if (text == null || text.isBlank()) {
            return DateInterpretation.empty();
        }
        Matcher isoMatcher = ISO_OFFSET_PATTERN.matcher(text);
        if (isoMatcher.find()) {
            try {
                OffsetDateTime odt = OffsetDateTime.parse(isoMatcher.group(1));
                return new DateInterpretation(
                        isoMatcher.group(1),
                        odt.toString(),
                        odt.getOffset().getId(),
                        true
                );
            } catch (DateTimeParseException ignored) {
                // Fall through
            }
        }

        Matcher matcher = DATE_AND_TIME_PATTERN.matcher(text);
        if (!matcher.find()) {
            return DateInterpretation.empty();
        }

        String rawDate = matcher.group(1);
        String rawTime = matcher.group(2);
        String rawTz = matcher.group(3);

        LocalDate date = tryParseDate(rawDate);
        if (date == null) {
            return DateInterpretation.empty();
        }

        String normalizedTz = normalizeTimezone(rawTz);
        LocalTime time = tryParseTime(rawTime);
        String normalizedIso;
        if (time != null) {
            LocalDateTime ldt = LocalDateTime.of(date, time);
            normalizedIso = normalizedTz != null ? ldt + normalizedTz : ldt.toString();
        } else {
            normalizedIso = date.toString();
        }

        return new DateInterpretation(
                matcher.group(0).trim(),
                normalizedIso,
                normalizedTz,
                true
        );
    }

    public DurationInterpretation parseDuration(String text) {
        if (text == null || text.isBlank()) {
            return DurationInterpretation.empty();
        }
        Matcher matcher = DURATION_PATTERN.matcher(text);
        if (!matcher.find()) {
            return DurationInterpretation.empty();
        }
        try {
            int value = Integer.parseInt(matcher.group(1));
            String rawUnit = matcher.group(2).toLowerCase(Locale.ROOT);
            String unit;
            if (rawUnit.contains("day")) {
                unit = "DAYS";
            } else if (rawUnit.contains("month")) {
                unit = "MONTHS";
            } else if (rawUnit.contains("financial")) {
                unit = "FINANCIAL_YEARS";
            } else {
                unit = "YEARS";
            }
            return new DurationInterpretation(value, unit, matcher.group(0).trim(), true);
        } catch (NumberFormatException ex) {
            return DurationInterpretation.empty();
        }
    }

    private LocalDate tryParseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().replaceAll("\\s+", " ");
        for (DateTimeFormatter formatter : DATE_FORMATTERS) {
            try {
                return LocalDate.parse(normalized, formatter);
            } catch (DateTimeParseException ignored) {
                // Try next format
            }
        }
        return null;
    }

    private LocalTime tryParseTime(String rawTime) {
        if (rawTime == null || rawTime.isBlank()) {
            return null;
        }
        String cleaned = rawTime.trim()
                .replace('.', ':')
                .replaceAll("(?i)\\s*(hrs?|hours?)\\b", "")
                .replaceAll("\\s+", " ")
                .trim();
        for (DateTimeFormatter formatter : TIME_FORMATTERS) {
            try {
                return LocalTime.parse(cleaned, formatter);
            } catch (DateTimeParseException ignored) {
                // Try next format
            }
        }
        return null;
    }

    private String normalizeTimezone(String rawTz) {
        if (rawTz == null || rawTz.isBlank()) {
            return null;
        }
        String upper = rawTz.trim().toUpperCase(Locale.ROOT);
        return switch (upper) {
            case "IST" -> "+05:30";
            case "UTC", "GMT" -> "Z";
            default -> upper;
        };
    }

    public record DateInterpretation(
            String rawDateText,
            String normalizedIsoText,
            String explicitTimezone,
            boolean parsed) {
        public static DateInterpretation empty() {
            return new DateInterpretation(null, null, null, false);
        }
    }

    public record DurationInterpretation(
            Integer durationValue,
            String durationUnit,
            String rawText,
            boolean parsed) {
        static DurationInterpretation empty() {
            return new DurationInterpretation(null, null, null, false);
        }
    }
}

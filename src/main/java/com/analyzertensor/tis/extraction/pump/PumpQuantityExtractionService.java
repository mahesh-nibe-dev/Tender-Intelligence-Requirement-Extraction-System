package com.analyzertensor.tis.extraction.pump;

import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Interprets total, working/duty, and standby pump quantities from heterogeneous tender expressions
 * while detecting internal contradictions without assuming total == duty.
 */
@Service
public class PumpQuantityExtractionService {

    private static final Map<String, Integer> NUMBER_WORDS = Map.ofEntries(
            Map.entry("one", 1),
            Map.entry("two", 2),
            Map.entry("three", 3),
            Map.entry("four", 4),
            Map.entry("five", 5),
            Map.entry("six", 6),
            Map.entry("seven", 7),
            Map.entry("eight", 8),
            Map.entry("nine", 9),
            Map.entry("ten", 10),
            Map.entry("eleven", 11),
            Map.entry("twelve", 12)
    );

    private static final String NUM_TOKEN = "(\\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)";

    private static final Pattern WS_COMPACT = Pattern.compile(
            "\\b" + NUM_TOKEN + "\\s*W\\s*\\+\\s*" + NUM_TOKEN + "\\s*S\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern WORKING_STANDBY_WORDS = Pattern.compile(
            "\\b" + NUM_TOKEN + "\\s*(?:working|duty|operating)\\s*(?:\\+|and|&|,)\\s*" + NUM_TOKEN + "\\s*(?:stand[- ]?by|sb)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern TOTAL_BEFORE_UNIT = Pattern.compile(
            "\\b" + NUM_TOKEN + "\\s*(?:nos|no|units?|sets?|pumps?|pump\\s+sets?)\\b\\.?",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern LABELED_QTY = Pattern.compile(
            "\\b(?:qty|quantity)\\s*[:\\-=]?\\s*" + NUM_TOKEN + "\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern PLAIN_INTEGER = Pattern.compile("^\\s*(\\d{1,4})\\s*$");

    public QuantityInterpretation extract(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return QuantityInterpretation.notStated();
        }
        String trimmed = rawText.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.equals("not stated") || lower.equals("not_stated") || lower.equals("n/a") || lower.equals("-")) {
            return QuantityInterpretation.notStated();
        }

        Integer working = null;
        Integer standby = null;
        String wsWording = null;

        Matcher compactMatcher = WS_COMPACT.matcher(trimmed);
        if (compactMatcher.find()) {
            working = parseNumberToken(compactMatcher.group(1));
            standby = parseNumberToken(compactMatcher.group(2));
            wsWording = compactMatcher.group().trim();
        } else {
            Matcher wordsMatcher = WORKING_STANDBY_WORDS.matcher(trimmed);
            if (wordsMatcher.find()) {
                working = parseNumberToken(wordsMatcher.group(1));
                standby = parseNumberToken(wordsMatcher.group(2));
                wsWording = wordsMatcher.group().trim();
            }
        }

        Integer statedTotal = null;
        String totalWording = null;

        Matcher labeledMatcher = LABELED_QTY.matcher(trimmed);
        if (labeledMatcher.find()) {
            statedTotal = parseNumberToken(labeledMatcher.group(1));
            totalWording = labeledMatcher.group().trim();
        } else {
            Matcher unitMatcher = TOTAL_BEFORE_UNIT.matcher(trimmed);
            if (unitMatcher.find()) {
                statedTotal = parseNumberToken(unitMatcher.group(1));
                totalWording = unitMatcher.group().trim();
            } else {
                Matcher plainMatcher = PLAIN_INTEGER.matcher(trimmed);
                if (plainMatcher.matches()) {
                    statedTotal = parseNumberToken(plainMatcher.group(1));
                    totalWording = plainMatcher.group(1);
                }
            }
        }

        if (statedTotal == null && working == null && standby == null) {
            return QuantityInterpretation.notStated();
        }

        String wording = buildWording(totalWording, wsWording, trimmed);

        if (working != null && standby != null) {
            int sum = working + standby;
            if (statedTotal != null && statedTotal != sum) {
                return new QuantityInterpretation(
                        statedTotal,
                        working,
                        standby,
                        ExtractionValueStatus.CONFLICTING,
                        wording,
                        "Stated total quantity (" + statedTotal + ") conflicts with working (" + working
                                + ") + standby (" + standby + ") = " + sum + "."
                );
            }
            int resolvedTotal = statedTotal != null ? statedTotal : sum;
            return new QuantityInterpretation(
                    resolvedTotal,
                    working,
                    standby,
                    ExtractionValueStatus.EXTRACTED,
                    wording,
                    null
            );
        }

        return new QuantityInterpretation(
                statedTotal,
                null,
                null,
                ExtractionValueStatus.EXTRACTED,
                wording,
                null
        );
    }

    private Integer parseNumberToken(String token) {
        if (token == null) {
            return null;
        }
        String lower = token.toLowerCase(Locale.ROOT).trim();
        if (NUMBER_WORDS.containsKey(lower)) {
            return NUMBER_WORDS.get(lower);
        }
        try {
            return Integer.parseInt(lower);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String buildWording(String totalWording, String wsWording, String full) {
        if (totalWording != null && wsWording != null) {
            return totalWording + " (" + wsWording + ")";
        }
        if (wsWording != null) {
            return wsWording;
        }
        if (totalWording != null) {
            return totalWording;
        }
        return full.length() > 256 ? full.substring(0, 256) : full;
    }

    public record QuantityInterpretation(
            Integer totalQuantity,
            Integer workingCount,
            Integer standbyCount,
            ExtractionValueStatus status,
            String sourceWording,
            String conflictNote
    ) {
        public static QuantityInterpretation notStated() {
            return new QuantityInterpretation(null, null, null, ExtractionValueStatus.NOT_STATED, null, null);
        }
    }
}

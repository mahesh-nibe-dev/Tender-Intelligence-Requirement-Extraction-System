package com.analyzertensor.tis.normalization;

import com.analyzertensor.tis.common.enums.ComparisonOperator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Normalizes monetary amounts, scales (Lakh, Crore, Million, Thousand), explicit currency codes,
 * percentages, and comparison operators without guessing unstated currencies.
 */
@Service
public class MonetaryNormalizationService {

    private static final Pattern CURRENCY_PREFIX_AMOUNT = Pattern.compile(
            "(INR|Rs\\.?|Rupees|₹|USD|US\\$|\\$|EUR|€|GBP|£)\\s*([0-9]+(?:,[0-9]{2,3})*(?:\\.[0-9]+)?)"
                    + "(?:\\s*(crores?|cr\\.?|lakhs?|lacs?|millions?|mn|billions?|bn|thousands?|k))?",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern AMOUNT_WITH_SCALE_ONLY = Pattern.compile(
            "([0-9]+(?:,[0-9]{2,3})*(?:\\.[0-9]+)?)\\s*(crores?|cr\\.?|lakhs?|lacs?|millions?|mn|billions?|bn)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern AMOUNT_SUFFIX_CURRENCY = Pattern.compile(
            "([0-9]+(?:,[0-9]{2,3})*(?:\\.[0-9]+)?)\\s*(INR|USD|EUR|GBP)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern PERCENTAGE_PATTERN = Pattern.compile(
            "([0-9]+(?:\\.[0-9]+)?)\\s*(?:%|percent|per\\s*cent)",
            Pattern.CASE_INSENSITIVE
    );

    public MonetaryInterpretation parseMonetary(String text) {
        if (text == null || text.isBlank()) {
            return MonetaryInterpretation.empty();
        }
        ComparisonOperator op = detectComparisonOperator(text);
        BigDecimal pct = extractPercentage(text);

        Matcher mPrefix = CURRENCY_PREFIX_AMOUNT.matcher(text);
        if (mPrefix.find()) {
            String currency = normalizeCurrencyToken(mPrefix.group(1));
            BigDecimal rawNum = parseDecimal(mPrefix.group(2));
            BigDecimal scale = scaleFactor(mPrefix.group(3));
            BigDecimal normalized = rawNum == null ? null : rawNum.multiply(scale).setScale(2, RoundingMode.HALF_UP);
            return new MonetaryInterpretation(
                    mPrefix.group(0).trim(),
                    rawNum,
                    currency,
                    normalized,
                    pct,
                    op,
                    normalized == null ? null : (currency != null ? currency + " " + normalized.toPlainString() : normalized.toPlainString())
            );
        }

        Matcher mSuffix = AMOUNT_SUFFIX_CURRENCY.matcher(text);
        if (mSuffix.find()) {
            String currency = normalizeCurrencyToken(mSuffix.group(2));
            BigDecimal rawNum = parseDecimal(mSuffix.group(1));
            BigDecimal normalized = rawNum == null ? null : rawNum.setScale(2, RoundingMode.HALF_UP);
            return new MonetaryInterpretation(
                    mSuffix.group(0).trim(),
                    rawNum,
                    currency,
                    normalized,
                    pct,
                    op,
                    normalized == null ? null : currency + " " + normalized.toPlainString()
            );
        }

        Matcher mScaleOnly = AMOUNT_WITH_SCALE_ONLY.matcher(text);
        if (mScaleOnly.find()) {
            BigDecimal rawNum = parseDecimal(mScaleOnly.group(1));
            BigDecimal scale = scaleFactor(mScaleOnly.group(2));
            BigDecimal normalized = rawNum == null ? null : rawNum.multiply(scale).setScale(2, RoundingMode.HALF_UP);
            // Notice currency is preserved as null when unstated!
            return new MonetaryInterpretation(
                    mScaleOnly.group(0).trim(),
                    rawNum,
                    null,
                    normalized,
                    pct,
                    op,
                    normalized == null ? null : normalized.toPlainString()
            );
        }

        return new MonetaryInterpretation(null, null, null, null, pct, op, null);
    }

    public BigDecimal extractPercentage(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher m = PERCENTAGE_PATTERN.matcher(text);
        if (m.find()) {
            return parseDecimal(m.group(1));
        }
        return null;
    }

    public ComparisonOperator detectComparisonOperator(String text) {
        if (text == null || text.isBlank()) {
            return ComparisonOperator.NOT_STATED;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains(">=") || containsAny(lower, "at least", "minimum", "not less than", "not lower than", "min.")) {
            return ComparisonOperator.GTE;
        }
        if (lower.contains("<=") || containsAny(lower, "at most", "up to", "upto", "maximum", "not exceeding", "not more than")) {
            return ComparisonOperator.LTE;
        }
        if (lower.contains(">") || containsAny(lower, "more than", "greater than", "exceeding", "above")) {
            return ComparisonOperator.GT;
        }
        if (lower.contains("<") || containsAny(lower, "less than", "below", "under")) {
            return ComparisonOperator.LT;
        }
        if (lower.contains("equal to") || lower.contains("exactly")) {
            return ComparisonOperator.EQ;
        }
        return ComparisonOperator.NOT_STATED;
    }

    private String normalizeCurrencyToken(String token) {
        if (token == null) {
            return null;
        }
        String clean = token.trim().toUpperCase(Locale.ROOT);
        if (clean.startsWith("INR") || clean.startsWith("RS") || clean.startsWith("RUPEE") || clean.equals("₹")) {
            return "INR";
        }
        if (clean.contains("USD") || clean.contains("$")) {
            return "USD";
        }
        if (clean.contains("EUR") || clean.equals("€")) {
            return "EUR";
        }
        if (clean.contains("GBP") || clean.equals("£")) {
            return "GBP";
        }
        return clean;
    }

    private BigDecimal scaleFactor(String scaleToken) {
        if (scaleToken == null || scaleToken.isBlank()) {
            return BigDecimal.ONE;
        }
        String lower = scaleToken.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("cr")) {
            return new BigDecimal("10000000");
        }
        if (lower.startsWith("la")) {
            return new BigDecimal("100000");
        }
        if (lower.startsWith("m")) {
            return new BigDecimal("1000000");
        }
        if (lower.startsWith("b")) {
            return new BigDecimal("1000000000");
        }
        if (lower.startsWith("th") || lower.equals("k")) {
            return new BigDecimal("1000");
        }
        return BigDecimal.ONE;
    }

    private BigDecimal parseDecimal(String numToken) {
        if (numToken == null || numToken.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(numToken.replace(",", "").trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    public record MonetaryInterpretation(
            String rawAmountText,
            BigDecimal amountNumeric,
            String currencyCode,
            BigDecimal normalizedAmount,
            BigDecimal percentageValue,
            ComparisonOperator comparisonOperator,
            String normalizedDisplay) {
        static MonetaryInterpretation empty() {
            return new MonetaryInterpretation(null, null, null, null, null, ComparisonOperator.NOT_STATED, null);
        }
    }
}

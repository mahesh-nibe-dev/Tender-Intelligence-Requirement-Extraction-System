package com.analyzertensor.tis.extraction.bid;

import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.ComparisonOperator;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.LogicalOperator;
import com.analyzertensor.tis.extraction.bid.BidConditionClassificationService.ClassificationResult;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.BidConditionCandidate;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.ClauseContext;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.ExtractedConditionValueDraft;
import com.analyzertensor.tis.normalization.DateNormalizationService;
import com.analyzertensor.tis.normalization.DateNormalizationService.DurationInterpretation;
import com.analyzertensor.tis.normalization.MonetaryNormalizationService;
import com.analyzertensor.tis.normalization.MonetaryNormalizationService.MonetaryInterpretation;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Extracts financial qualification requirements including average/minimum annual turnover,
 * net worth, positive net-worth rules, solvency, credit lines, audited financials,
 * CA certificates, and financial-year ranges while strictly separating estimated project cost.
 */
@Service
public class FinancialQualificationExtractionService {

    private static final Pattern FY_RANGE_SPAN = Pattern.compile(
            "(?:FY\\s*)?(20\\d{2}\\s*[-/]\\s*(?:20)?\\d{2})\\s*(?:to|through|[-–])\\s*(?:FY\\s*)?(20\\d{2}\\s*[-/]\\s*(?:20)?\\d{2})",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern FY_LIST = Pattern.compile(
            "(?:FY\\s*|financial\\s+years?\\s*)((?:20\\d{2}\\s*[-/]\\s*(?:20)?\\d{2})(?:\\s*(?:,|and|&)\\s*(?:FY\\s*)?20\\d{2}\\s*[-/]\\s*(?:20)?\\d{2})+)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern LAST_N_FY = Pattern.compile(
            "\\b(?:last|preceding|previous|past)\\s+(\\d+|three|five|two|four)\\s+(?:consecutive\\s+)?financial\\s+years?\\b",
            Pattern.CASE_INSENSITIVE
    );

    private final MonetaryNormalizationService monetaryService;
    private final DateNormalizationService dateService;

    public FinancialQualificationExtractionService(
            MonetaryNormalizationService monetaryService,
            DateNormalizationService dateService) {
        this.monetaryService = monetaryService;
        this.dateService = dateService;
    }

    public BidConditionCandidate extract(
            String clauseText,
            ClassificationResult classification,
            ClauseContext context) {
        String trimmed = clauseText.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);

        String subType = detectFinancialSubType(lower);
        MonetaryInterpretation money = monetaryService.parseMonetary(trimmed);
        DurationInterpretation duration = extractFinancialPeriod(trimmed);
        String fyRange = extractFinancialYearRange(trimmed);

        boolean positiveNetWorth = lower.contains("positive net worth") || lower.contains("positive net-worth");
        boolean caCertified = lower.contains("ca certificate") || lower.contains("chartered accountant");
        boolean auditedRequired = lower.contains("audited balance sheet") || lower.contains("audited financial");

        String title = buildTitle(subType, classification);
        String normalizedValue = money.normalizedDisplay() != null
                ? money.normalizedDisplay()
                : (positiveNetWorth ? "POSITIVE" : (money.percentageValue() != null
                ? money.percentageValue().stripTrailingZeros().toPlainString() + "%"
                : "QUALITATIVE_REQUIREMENT"));

        BidConditionStatus status = BidConditionStatus.EXTRACTED;
        String notes = buildNotes(positiveNetWorth, caCertified, auditedRequired, money, duration, fyRange);
        if (money.normalizedAmount() == null && !positiveNetWorth && !caCertified && !auditedRequired
                && money.percentageValue() == null) {
            status = BidConditionStatus.REQUIRES_REVIEW;
        }

        String summary = buildSummary(title, money, fyRange, duration, positiveNetWorth);
        BigDecimal numericVal = money.normalizedAmount() != null ? money.normalizedAmount() : money.percentageValue();

        ExtractedConditionValueDraft valueDraft = new ExtractedConditionValueDraft(
                money.rawAmountText() != null ? money.rawAmountText() : trimmed,
                normalizedValue,
                numericVal,
                money.currencyCode(),
                money.currencyCode(),
                status == BidConditionStatus.EXTRACTED ? ExtractionValueStatus.EXTRACTED : ExtractionValueStatus.AMBIGUOUS,
                context.precedenceRank(),
                context.corrigendumId(),
                classification.confidence(),
                context.sourceReference(),
                trimmed,
                notes
        );

        return new BidConditionCandidate(
                (BidConditionCategory.FINANCIAL_QUALIFICATION.name() + "::" + subType + "::"
                        + classification.applicability().name() + "::"
                        + (classification.clauseNumber() == null ? "" : classification.clauseNumber()))
                        .replaceAll("[^A-Za-z0-9:_]", "_"),
                BidConditionCategory.FINANCIAL_QUALIFICATION,
                subType,
                title,
                trimmed,
                summary,
                classification.requirementLevel(),
                classification.applicability(),
                LogicalOperator.NONE,
                0,
                money.comparisonOperator(),
                money.rawAmountText() != null ? money.comparisonOperator().symbol() + " " + money.rawAmountText() : trimmed,
                money.amountNumeric(),
                money.currencyCode(),
                money.normalizedAmount(),
                money.percentageValue(),
                duration.durationValue(),
                duration.durationUnit(),
                null,
                fyRange,
                null,
                null,
                null,
                null,
                null,
                classification.clauseNumber(),
                status,
                classification.confidence(),
                trimmed,
                notes,
                context.sourceReference(),
                valueDraft,
                List.of()
        );
    }

    private String detectFinancialSubType(String lower) {
        if (lower.contains("average annual turnover") || lower.contains("average turnover")) {
            return "AVERAGE_ANNUAL_TURNOVER";
        }
        if (lower.contains("minimum annual turnover") || lower.contains("minimum turnover")) {
            return "MINIMUM_ANNUAL_TURNOVER";
        }
        if (lower.contains("annual turnover") || lower.contains("turnover")) {
            return "ANNUAL_TURNOVER";
        }
        if (lower.contains("net worth") || lower.contains("net-worth")) {
            return "NET_WORTH";
        }
        if (lower.contains("solvency") || lower.contains("credit facility") || lower.contains("working capital")) {
            return "SOLVENCY_AND_CREDIT";
        }
        if (lower.contains("audited") || lower.contains("balance sheet") || lower.contains("ca certificate") || lower.contains("chartered accountant")) {
            return "FINANCIAL_STATEMENTS_AUDIT";
        }
        return "FINANCIAL_CAPACITY";
    }

    private DurationInterpretation extractFinancialPeriod(String text) {
        Matcher m = LAST_N_FY.matcher(text);
        if (m.find()) {
            String token = m.group(1).toLowerCase(Locale.ROOT);
            int years = switch (token) {
                case "two" -> 2;
                case "three" -> 3;
                case "four" -> 4;
                case "five" -> 5;
                default -> Integer.parseInt(token);
            };
            return new DurationInterpretation(years, "FINANCIAL_YEARS", m.group(0).trim(), true);
        }
        return dateService.parseDuration(text);
    }

    private String extractFinancialYearRange(String text) {
        Matcher span = FY_RANGE_SPAN.matcher(text);
        if (span.find()) {
            return span.group(1).replaceAll("\\s+", "") + " to " + span.group(2).replaceAll("\\s+", "");
        }
        Matcher list = FY_LIST.matcher(text);
        if (list.find()) {
            return list.group(1).replaceAll("\\s+", " ").trim();
        }
        return null;
    }

    private String buildTitle(String subType, ClassificationResult cls) {
        String label = switch (subType) {
            case "AVERAGE_ANNUAL_TURNOVER" -> "Average Annual Turnover";
            case "MINIMUM_ANNUAL_TURNOVER" -> "Minimum Annual Turnover";
            case "ANNUAL_TURNOVER" -> "Annual Turnover";
            case "NET_WORTH" -> "Net Worth Requirement";
            case "SOLVENCY_AND_CREDIT" -> "Bank Solvency / Credit Facility";
            case "FINANCIAL_STATEMENTS_AUDIT" -> "Audited Financial Statements / CA Certificate";
            default -> "Financial Qualification";
        };
        return cls.applicability().name().equals("ALL_BIDDERS")
                ? label
                : label + " [" + cls.applicability().name() + "]";
    }

    private String buildSummary(
            String title,
            MonetaryInterpretation money,
            String fyRange,
            DurationInterpretation duration,
            boolean positiveNetWorth) {
        List<String> parts = new ArrayList<>();
        parts.add(title);
        if (money.normalizedDisplay() != null) {
            parts.add(money.comparisonOperator().symbol() + " " + money.normalizedDisplay());
        } else if (positiveNetWorth) {
            parts.add("Positive Net Worth required");
        }
        if (fyRange != null) {
            parts.add("FY: " + fyRange);
        } else if (duration.parsed()) {
            parts.add("Period: " + duration.durationValue() + " " + duration.durationUnit());
        }
        return String.join(" | ", parts);
    }

    private String buildNotes(
            boolean positiveNetWorth,
            boolean caCertified,
            boolean auditedRequired,
            MonetaryInterpretation money,
            DurationInterpretation duration,
            String fyRange) {
        List<String> notes = new ArrayList<>();
        if (positiveNetWorth) {
            notes.add("Positive net worth explicitly mandated");
        }
        if (caCertified) {
            notes.add("CA certification required");
        }
        if (auditedRequired) {
            notes.add("Audited balance sheet/P&L required");
        }
        if (money.normalizedAmount() != null && money.currencyCode() == null) {
            notes.add("Currency not explicitly specified in source text (preserved null)");
        }
        if (fyRange != null) {
            notes.add("Financial year span: " + fyRange);
        } else if (duration.parsed()) {
            notes.add("Evaluation window: " + duration.rawText());
        }
        return notes.isEmpty() ? null : String.join("; ", notes);
    }
}

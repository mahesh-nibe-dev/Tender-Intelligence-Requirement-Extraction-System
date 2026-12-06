package com.analyzertensor.tis.extraction.bid;

import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.BidderApplicability;
import com.analyzertensor.tis.common.enums.ComparisonOperator;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.LogicalOperator;
import com.analyzertensor.tis.common.enums.RequirementLevel;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Extracts bidder eligibility, technical qualification, similar-work experience (1 vs 2 each vs 3 combined),
 * registrations, consortium rules, and compound AND/OR qualification trees without flattening logic.
 */
@Service
public class TechnicalQualificationExtractionService {

    private static final Map<String, Integer> WORD_NUMBERS = Map.ofEntries(
            Map.entry("one", 1), Map.entry("single", 1), Map.entry("two", 2),
            Map.entry("three", 3), Map.entry("four", 4), Map.entry("five", 5),
            Map.entry("six", 6), Map.entry("seven", 7), Map.entry("eight", 8),
            Map.entry("ten", 10)
    );

    private static final Pattern PROJECT_COUNT_PATTERN = Pattern.compile(
            "\\b(\\d+|one|single|two|three|four|five|six|seven|eight|ten)\\s+"
                    + "(?:completed\\s+|similar\\s+|eligible\\s+){0,2}"
                    + "(?:similar\\s+works?|similar\\s+projects?|works?|projects?|contracts?|orders?|installations?)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SPLIT_OR_BRANCHES = Pattern.compile(
            "(?:\\s*;?\\s*(?:OR|\\bor\\b)\\s+(?=\\(?[a-z0-9][.)]|\\d+|one\\b|two\\b|three\\b|at\\s+least|similar)|"
                    + "\\s+or\\s+(?=(?:one|single|two|three|at\\s+least\\s+\\d+|\\d+)\\s+(?:similar\\s+)?(?:works?|projects?)))",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SPLIT_AND_BRANCHES = Pattern.compile(
            "\\s*(?:;\\s*AND\\s+|\\bAND\\b\\s+(?=(?:minimum|at\\s+least|average|valid|must|should|ISO)))",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern EXEMPTION_PATTERN = Pattern.compile(
            "(?:except|exempt(?:ed)?\\s+for|relaxation\\s+(?:for|to)|unless)\\s+([^.;]+)",
            Pattern.CASE_INSENSITIVE
    );

    private final MonetaryNormalizationService monetaryService;
    private final DateNormalizationService dateService;
    private final BidConditionClassificationService classifier;
    private final FinancialQualificationExtractionService financialExtractor;

    public TechnicalQualificationExtractionService(
            MonetaryNormalizationService monetaryService,
            DateNormalizationService dateService,
            BidConditionClassificationService classifier,
            FinancialQualificationExtractionService financialExtractor) {
        this.monetaryService = monetaryService;
        this.dateService = dateService;
        this.classifier = classifier;
        this.financialExtractor = financialExtractor;
    }

    public boolean isCompoundClause(String clauseText) {
        if (clauseText == null || clauseText.isBlank()) {
            return false;
        }
        String trimmed = clauseText.trim();
        return SPLIT_OR_BRANCHES.split(trimmed).length >= 2 || SPLIT_AND_BRANCHES.split(trimmed).length >= 2;
    }

    public BidConditionCandidate extract(
            String clauseText,
            ClassificationResult classification,
            ClauseContext context) {
        String trimmed = clauseText.trim();

        // 1. Check for OR compound branches (e.g. "Either 1 work >= 80% OR 2 works each >= 50% OR 3 works combined >= 40%")
        String[] orParts = SPLIT_OR_BRANCHES.split(trimmed);
        if (orParts.length >= 2) {
            return buildCompoundCandidate(
                    trimmed, classification, context, LogicalOperator.OR, List.of(orParts));
        }

        // 2. Check for AND compound branches (e.g. "Minimum 5 years experience AND average annual turnover ...")
        String[] andParts = SPLIT_AND_BRANCHES.split(trimmed);
        if (andParts.length >= 2) {
            return buildCompoundCandidate(
                    trimmed, classification, context, LogicalOperator.AND, List.of(andParts));
        }

        // 3. Single leaf condition
        return buildLeafCandidate(trimmed, classification, context, LogicalOperator.NONE, 0);
    }

    private BidConditionCandidate buildCompoundCandidate(
            String fullText,
            ClassificationResult classification,
            ClauseContext context,
            LogicalOperator operator,
            List<String> branches) {
        List<BidConditionCandidate> children = new ArrayList<>();
        int idx = 1;
        for (String rawBranch : branches) {
            String branchText = cleanBranchPrefix(rawBranch);
            if (branchText.length() < 8) {
                continue;
            }
            ClassificationResult branchCls = classifier.classify(branchText, context);
            ClassificationResult effectiveCls = branchCls.rejectedAsFalsePositive() ? classification : branchCls;
            if (effectiveCls.category() == BidConditionCategory.FINANCIAL_QUALIFICATION) {
                BidConditionCandidate fin = financialExtractor.extract(branchText, effectiveCls, context);
                children.add(new BidConditionCandidate(
                        fin.logicalKey(), fin.category(), fin.subType(), fin.title(), fin.originalText(),
                        fin.structuredSummary(), fin.requirementLevel(), fin.applicability(), operator, idx,
                        fin.thresholdOperator(), fin.thresholdWording(), fin.amountNumeric(), fin.currencyCode(),
                        fin.normalizedAmount(), fin.percentageValue(), fin.durationValue(), fin.durationUnit(),
                        fin.requiredCount(), fin.financialYearRange(), fin.eventDateType(), fin.eventTimestampText(),
                        fin.locationText(), fin.paymentMethods(), fin.exceptionsExemptions(), fin.clauseNumber(),
                        fin.extractionStatus(), fin.confidence(), fin.evidenceText(), fin.interpretationNotes(),
                        fin.primarySourceReference(), fin.valueDraft(), List.of()
                ));
            } else {
                children.add(buildLeafCandidate(branchText, effectiveCls, context, operator, idx));
            }
            idx++;
        }

        DurationInterpretation duration = dateService.parseDuration(fullText);
        String exceptions = extractExceptions(fullText);
        String title = buildCompoundTitle(classification.category(), operator, children.size());
        String summary = operator.name() + " compound criterion with " + children.size() + " branches"
                + (duration.parsed() ? " (" + duration.rawText() + ")" : "");
        BidConditionStatus status = children.size() < 2
                ? BidConditionStatus.REQUIRES_REVIEW
                : BidConditionStatus.EXTRACTED;

        ExtractedConditionValueDraft valueDraft = new ExtractedConditionValueDraft(
                fullText,
                summary,
                null,
                null,
                null,
                status == BidConditionStatus.EXTRACTED ? ExtractionValueStatus.EXTRACTED : ExtractionValueStatus.AMBIGUOUS,
                context.precedenceRank(),
                context.corrigendumId(),
                classification.confidence(),
                context.sourceReference(),
                fullText,
                "Compound " + operator.name() + " logical condition"
        );

        return new BidConditionCandidate(
                buildLogicalKey(classification.category(), title, context.clauseNumber()),
                classification.category(),
                "COMPOUND_" + operator.name(),
                title,
                fullText,
                summary,
                classification.requirementLevel(),
                classification.applicability(),
                operator,
                0,
                ComparisonOperator.NOT_STATED,
                fullText,
                null,
                null,
                null,
                null,
                duration.durationValue(),
                duration.durationUnit(),
                null,
                null,
                null,
                null,
                null,
                null,
                exceptions,
                classification.clauseNumber(),
                status,
                classification.confidence(),
                fullText,
                children.size() < 2
                        ? "Compound " + operator.name() + " phrasing detected but fewer than 2 structured branches parsed; preserved for review."
                        : "Preserved " + operator.name() + " hierarchy across " + children.size() + " sub-conditions without flattening.",
                context.sourceReference(),
                valueDraft,
                children
        );
    }

    private BidConditionCandidate buildLeafCandidate(
            String text,
            ClassificationResult classification,
            ClauseContext context,
            LogicalOperator parentOperator,
            int groupOrder) {
        String lower = text.toLowerCase(Locale.ROOT);
        MonetaryInterpretation money = monetaryService.parseMonetary(text);
        DurationInterpretation duration = dateService.parseDuration(text);
        Integer count = extractProjectCount(text);
        String exceptions = extractExceptions(text);

        String subType = detectSubType(classification.category(), lower, count);
        String wordingQualifier = detectWordingQualifier(lower);
        String thresholdWording = buildThresholdWording(text, count, wordingQualifier, money, duration);
        String title = buildLeafTitle(classification.category(), subType, classification.applicability(), wordingQualifier);
        String summary = buildLeafSummary(title, money, duration, count, wordingQualifier, text);

        String normalizedVal = money.normalizedDisplay() != null
                ? money.normalizedDisplay()
                : (money.percentageValue() != null ? money.percentageValue().stripTrailingZeros().toPlainString() + "%" : summary);

        BidConditionStatus status = isVagueOrUncertain(lower, money, duration, count)
                ? BidConditionStatus.REQUIRES_REVIEW
                : BidConditionStatus.EXTRACTED;

        ExtractedConditionValueDraft valueDraft = new ExtractedConditionValueDraft(
                text,
                normalizedVal,
                money.normalizedAmount() != null ? money.normalizedAmount()
                        : (money.percentageValue() != null ? money.percentageValue()
                        : (count != null ? BigDecimal.valueOf(count) : null)),
                money.currencyCode(),
                money.currencyCode(),
                status == BidConditionStatus.EXTRACTED ? ExtractionValueStatus.EXTRACTED : ExtractionValueStatus.AMBIGUOUS,
                context.precedenceRank(),
                context.corrigendumId(),
                classification.confidence(),
                context.sourceReference(),
                text,
                wordingQualifier == null ? null : "Scope qualifier: " + wordingQualifier
        );

        return new BidConditionCandidate(
                buildLogicalKey(classification.category(), title + "_" + groupOrder, context.clauseNumber()),
                classification.category(),
                subType,
                title,
                text,
                summary,
                classification.requirementLevel(),
                classification.applicability(),
                parentOperator,
                groupOrder,
                money.comparisonOperator(),
                thresholdWording,
                money.amountNumeric(),
                money.currencyCode(),
                money.normalizedAmount(),
                money.percentageValue(),
                duration.durationValue(),
                duration.durationUnit(),
                count,
                null,
                null,
                null,
                null,
                null,
                exceptions,
                classification.clauseNumber(),
                status,
                classification.confidence(),
                text,
                buildInterpretationNotes(lower, wordingQualifier, classification.applicability()),
                context.sourceReference(),
                valueDraft,
                List.of()
        );
    }

    private Integer extractProjectCount(String text) {
        Matcher m = PROJECT_COUNT_PATTERN.matcher(text);
        if (!m.find()) {
            return null;
        }
        String token = m.group(1).toLowerCase(Locale.ROOT);
        if (WORD_NUMBERS.containsKey(token)) {
            return WORD_NUMBERS.get(token);
        }
        try {
            return Integer.parseInt(token);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String detectWordingQualifier(String lower) {
        if (lower.contains("each costing") || lower.contains("each worth")
                || lower.contains("each of") || lower.contains("per project") || lower.contains("each work")) {
            return "PER_PROJECT";
        }
        if (lower.contains("combined") || lower.contains("aggregate") || lower.contains("total value of")) {
            return "COMBINED_VALUE";
        }
        if (lower.contains("single work") || lower.contains("one similar") || lower.contains("one completed")) {
            return "SINGLE_PROJECT";
        }
        return null;
    }

    private String detectSubType(BidConditionCategory category, String lower, Integer count) {
        if (category == BidConditionCategory.CONSORTIUM) {
            if (lower.contains("lead member") || lower.contains("lead partner")) {
                return "CONSORTIUM_LEAD_CRITERIA";
            }
            if (lower.contains("partner") || lower.contains("other member")) {
                return "CONSORTIUM_PARTNER_CRITERIA";
            }
            return "CONSORTIUM_ELIGIBILITY";
        }
        if (category == BidConditionCategory.REGISTRATION) {
            return "STATUTORY_REGISTRATION_LICENSE";
        }
        if (category == BidConditionCategory.EXPERIENCE) {
            if (lower.contains("government") || lower.contains("psu") || lower.contains("public sector")) {
                return "GOVT_PSU_EXPERIENCE";
            }
            if (count != null) {
                return "SIMILAR_WORK_PROJECTS";
            }
            return "EXPERIENCE_CRITERIA";
        }
        if (category == BidConditionCategory.TECHNICAL_QUALIFICATION) {
            if (lower.contains("iso ") || lower.contains("bis") || lower.contains("api")) {
                return "TECHNICAL_CERTIFICATION";
            }
            return "TECHNICAL_CAPABILITY";
        }
        return category.name();
    }

    private String buildThresholdWording(
            String text,
            Integer count,
            String wordingQualifier,
            MonetaryInterpretation money,
            DurationInterpretation duration) {
        List<String> parts = new ArrayList<>();
        if (count != null) {
            parts.add("Count=" + count + (wordingQualifier != null ? " (" + wordingQualifier + ")" : ""));
        }
        if (money.comparisonOperator() != ComparisonOperator.NOT_STATED) {
            parts.add("Operator=" + money.comparisonOperator().symbol());
        }
        if (money.rawAmountText() != null) {
            parts.add("Amount=" + money.rawAmountText());
        }
        if (money.percentageValue() != null) {
            parts.add("Percent=" + money.percentageValue().stripTrailingZeros().toPlainString() + "%");
        }
        if (duration.parsed()) {
            parts.add("Duration=" + duration.rawText());
        }
        return parts.isEmpty() ? text : String.join("; ", parts);
    }

    private String buildCompoundTitle(BidConditionCategory category, LogicalOperator op, int branches) {
        return category.name() + " (" + op.name() + " group of " + branches + " criteria)";
    }

    private String buildLeafTitle(
            BidConditionCategory category,
            String subType,
            BidderApplicability applicability,
            String qualifier) {
        String base = switch (category) {
            case EXPERIENCE -> qualifier != null ? "Similar Work (" + qualifier + ")" : "Similar Work / Past Experience";
            case TECHNICAL_QUALIFICATION -> "Technical Qualification";
            case CONSORTIUM -> "Consortium / JV Rule (" + applicability.name() + ")";
            case REGISTRATION -> "Registration / License";
            case ELIGIBILITY -> "Bidder Eligibility (" + applicability.name() + ")";
            default -> subType;
        };
        if (applicability != BidderApplicability.ALL_BIDDERS && !base.contains(applicability.name())) {
            return base + " [" + applicability.name() + "]";
        }
        return base;
    }

    private String buildLeafSummary(
            String title,
            MonetaryInterpretation money,
            DurationInterpretation duration,
            Integer count,
            String qualifier,
            String originalText) {
        StringBuilder sb = new StringBuilder(title);
        if (count != null) {
            sb.append(" | count: ").append(count);
        }
        if (qualifier != null) {
            sb.append(" [").append(qualifier).append("]");
        }
        if (money.normalizedDisplay() != null) {
            sb.append(" | value ").append(money.comparisonOperator().symbol()).append(" ").append(money.normalizedDisplay());
        } else if (money.percentageValue() != null) {
            sb.append(" | threshold ").append(money.comparisonOperator().symbol()).append(" ")
                    .append(money.percentageValue().stripTrailingZeros().toPlainString()).append("%");
        }
        if (duration.parsed()) {
            sb.append(" | period: ").append(duration.durationValue()).append(" ").append(duration.durationUnit());
        }
        if (sb.length() == title.length()) {
            sb.append(": ").append(originalText.length() > 160 ? originalText.substring(0, 160) + "..." : originalText);
        }
        return sb.toString();
    }

    private String buildInterpretationNotes(String lower, String qualifier, BidderApplicability applicability) {
        List<String> notes = new ArrayList<>();
        if (qualifier != null) {
            notes.add("Value evaluation mode: " + qualifier);
        }
        if (lower.contains("government") || lower.contains("psu") || lower.contains("public sector")) {
            notes.add("Requires Government/PSU/Public Sector client experience");
        }
        if (lower.contains("completion certificate")) {
            notes.add("Completion certificate required");
        }
        if (lower.contains("performance certificate") || lower.contains("satisfactory performance")) {
            notes.add("Performance certificate required");
        }
        if (applicability != BidderApplicability.ALL_BIDDERS) {
            notes.add("Applies specifically to " + applicability.name());
        }
        return notes.isEmpty() ? null : String.join("; ", notes);
    }

    private boolean isVagueOrUncertain(
            String lower,
            MonetaryInterpretation money,
            DurationInterpretation duration,
            Integer count) {
        return containsAny(lower, "tbd", "to be decided", "to be confirmed", "as applicable", "adequate experience")
                && money.normalizedAmount() == null
                && money.percentageValue() == null
                && !duration.parsed()
                && count == null;
    }

    private String extractExceptions(String text) {
        Matcher m = EXEMPTION_PATTERN.matcher(text);
        return m.find() ? m.group(0).trim() : null;
    }

    private String cleanBranchPrefix(String branch) {
        return branch.trim().replaceFirst("^\\(?[a-z0-9]{1,2}[.)]\\s*", "").trim();
    }

    private String buildLogicalKey(BidConditionCategory cat, String title, String clauseNumber) {
        String raw = cat.name() + "::" + (clauseNumber == null ? "" : clauseNumber) + "::" + title;
        return raw.replaceAll("[^A-Za-z0-9:_]", "_").toUpperCase(Locale.ROOT);
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}

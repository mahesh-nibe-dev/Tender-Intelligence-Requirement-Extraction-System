package com.analyzertensor.tis.extraction.bid;

import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.ComparisonOperator;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.LogicalOperator;
import com.analyzertensor.tis.common.enums.SubmissionDateType;
import com.analyzertensor.tis.extraction.bid.BidConditionClassificationService.ClassificationResult;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.BidConditionCandidate;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.ClauseContext;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.ExtractedConditionValueDraft;
import com.analyzertensor.tis.normalization.DateNormalizationService;
import com.analyzertensor.tis.normalization.DateNormalizationService.DateInterpretation;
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
 * Extracts EMD, tender/processing fees, bid validity periods, submission deadlines,
 * bid opening schedules, pre-bid meeting details, and clarification deadlines.
 */
@Service
public class BidSubmissionExtractionService {

    private static final Pattern VENUE_PATTERN = Pattern.compile(
            "(?:venue|location|held\\s+at|address)\\s*[:\\-]?\\s*([^.;\\n]{5,180})",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern EXEMPTION_PATTERN = Pattern.compile(
            "(?:exempt(?:ed|ion)?[^.;\\n]{4,180}|mse/nsic[^.;\\n]{4,140})",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern VALIDITY_EXTENSION_PATTERN = Pattern.compile(
            "(?:extend|extension)[^.;\\n]{6,180}",
            Pattern.CASE_INSENSITIVE
    );

    private final MonetaryNormalizationService monetaryService;
    private final DateNormalizationService dateService;

    public BidSubmissionExtractionService(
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
        BidConditionCategory category = classification.category();

        return switch (category) {
            case EMD -> extractEmd(trimmed, lower, classification, context);
            case TENDER_FEE -> extractTenderFee(trimmed, lower, classification, context);
            case BID_VALIDITY -> extractBidValidity(trimmed, lower, classification, context);
            case PRE_BID -> extractScheduleCondition(trimmed, lower, BidConditionCategory.PRE_BID,
                    SubmissionDateType.PRE_BID_MEETING, "Pre-Bid Meeting", classification, context);
            case CLARIFICATION -> extractScheduleCondition(trimmed, lower, BidConditionCategory.CLARIFICATION,
                    SubmissionDateType.CLARIFICATION_DEADLINE, "Clarification Deadline", classification, context);
            default -> {
                SubmissionDateType dateType = classifyDateType(lower, context);
                yield extractScheduleCondition(trimmed, lower, BidConditionCategory.SUBMISSION_DEADLINE,
                        dateType, labelForDateType(dateType), classification, context);
            }
        };
    }

    private BidConditionCandidate extractEmd(
            String text,
            String lower,
            ClassificationResult cls,
            ClauseContext context) {
        MonetaryInterpretation money = monetaryService.parseMonetary(text);
        String paymentMethods = extractPaymentMethods(lower);
        String exemptions = extractPatternMatch(EXEMPTION_PATTERN, text);
        DateInterpretation paymentDate = lower.contains("by ") || lower.contains("before ")
                ? dateService.parseDate(text)
                : DateInterpretation.empty();

        String normalizedVal = money.normalizedDisplay() != null
                ? money.normalizedDisplay()
                : (money.percentageValue() != null
                ? money.percentageValue().stripTrailingZeros().toPlainString() + "% of estimated value"
                : (exemptions != null ? "EXEMPTION_RULE" : "NOT_STATED"));

        BidConditionStatus status = (money.normalizedAmount() == null && money.percentageValue() == null && exemptions == null)
                ? BidConditionStatus.REQUIRES_REVIEW
                : BidConditionStatus.EXTRACTED;

        String rawForValue = money.rawAmountText() != null ? money.rawAmountText() : text;
        ExtractedConditionValueDraft valueDraft = new ExtractedConditionValueDraft(
                rawForValue,
                normalizedVal,
                money.normalizedAmount() != null ? money.normalizedAmount() : money.percentageValue(),
                money.currencyCode(),
                money.currencyCode(),
                status == BidConditionStatus.EXTRACTED ? ExtractionValueStatus.EXTRACTED : ExtractionValueStatus.AMBIGUOUS,
                context.precedenceRank(),
                context.corrigendumId(),
                cls.confidence(),
                context.sourceReference(),
                text,
                exemptions != null ? "Exemption: " + exemptions : null
        );

        String summary = "EMD: " + normalizedVal
                + (paymentMethods != null ? " | Modes: " + paymentMethods : "")
                + (exemptions != null ? " | Exemptions: " + exemptions : "");

        return new BidConditionCandidate(
                "EMD::EARNEST_MONEY_DEPOSIT",
                BidConditionCategory.EMD,
                "EARNEST_MONEY_DEPOSIT",
                "Earnest Money Deposit (EMD)",
                text,
                summary,
                cls.requirementLevel(),
                cls.applicability(),
                LogicalOperator.NONE,
                0,
                ComparisonOperator.EQ,
                money.rawAmountText(),
                money.amountNumeric(),
                money.currencyCode(),
                money.normalizedAmount(),
                money.percentageValue(),
                null,
                null,
                null,
                null,
                paymentDate.parsed() ? SubmissionDateType.PAYMENT_DEADLINE : null,
                paymentDate.parsed() ? paymentDate.normalizedIsoText() : null,
                null,
                paymentMethods,
                exemptions,
                cls.clauseNumber(),
                status,
                cls.confidence(),
                text,
                null,
                context.sourceReference(),
                valueDraft,
                List.of()
        );
    }

    private BidConditionCandidate extractTenderFee(
            String text,
            String lower,
            ClassificationResult cls,
            ClauseContext context) {
        MonetaryInterpretation money = monetaryService.parseMonetary(text);
        String paymentMethods = extractPaymentMethods(lower);
        String exemptions = extractPatternMatch(EXEMPTION_PATTERN, text);
        boolean processingFee = lower.contains("processing fee") && !lower.contains("tender fee");
        String subType = processingFee ? "BID_PROCESSING_FEE" : "TENDER_DOCUMENT_FEE";
        String title = processingFee ? "Bid Processing Fee" : "Tender Document Fee";

        String normalizedVal = money.normalizedDisplay() != null ? money.normalizedDisplay() : text;
        BidConditionStatus status = money.normalizedAmount() == null ? BidConditionStatus.REQUIRES_REVIEW : BidConditionStatus.EXTRACTED;

        ExtractedConditionValueDraft valueDraft = new ExtractedConditionValueDraft(
                money.rawAmountText() != null ? money.rawAmountText() : text,
                normalizedVal,
                money.normalizedAmount(),
                money.currencyCode(),
                money.currencyCode(),
                status == BidConditionStatus.EXTRACTED ? ExtractionValueStatus.EXTRACTED : ExtractionValueStatus.AMBIGUOUS,
                context.precedenceRank(),
                context.corrigendumId(),
                cls.confidence(),
                context.sourceReference(),
                text,
                lower.contains("non-refundable") ? "Non-refundable fee" : null
        );

        return new BidConditionCandidate(
                "TENDER_FEE::" + subType,
                BidConditionCategory.TENDER_FEE,
                subType,
                title,
                text,
                title + ": " + normalizedVal + (paymentMethods != null ? " | Modes: " + paymentMethods : ""),
                cls.requirementLevel(),
                cls.applicability(),
                LogicalOperator.NONE,
                0,
                ComparisonOperator.EQ,
                money.rawAmountText(),
                money.amountNumeric(),
                money.currencyCode(),
                money.normalizedAmount(),
                money.percentageValue(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                paymentMethods,
                exemptions,
                cls.clauseNumber(),
                status,
                cls.confidence(),
                text,
                lower.contains("non-refundable") ? "Non-refundable" : null,
                context.sourceReference(),
                valueDraft,
                List.of()
        );
    }

    private BidConditionCandidate extractBidValidity(
            String text,
            String lower,
            ClassificationResult cls,
            ClauseContext context) {
        DurationInterpretation duration = dateService.parseDuration(text);
        String extensionNote = extractPatternMatch(VALIDITY_EXTENSION_PATTERN, text);
        BidConditionStatus status = duration.parsed() ? BidConditionStatus.EXTRACTED : BidConditionStatus.REQUIRES_REVIEW;

        String normDisplay = duration.parsed()
                ? duration.durationValue() + " " + duration.durationUnit()
                : text;

        ExtractedConditionValueDraft valueDraft = new ExtractedConditionValueDraft(
                duration.parsed() ? duration.rawText() : text,
                normDisplay,
                duration.durationValue() != null ? BigDecimal.valueOf(duration.durationValue()) : null,
                duration.durationUnit(),
                duration.durationUnit(),
                status == BidConditionStatus.EXTRACTED ? ExtractionValueStatus.EXTRACTED : ExtractionValueStatus.AMBIGUOUS,
                context.precedenceRank(),
                context.corrigendumId(),
                cls.confidence(),
                context.sourceReference(),
                text,
                extensionNote
        );

        return new BidConditionCandidate(
                "BID_VALIDITY::PERIOD",
                BidConditionCategory.BID_VALIDITY,
                "BID_VALIDITY_PERIOD",
                "Bid Validity Period",
                text,
                "Bid valid for " + normDisplay + (extensionNote != null ? " (" + extensionNote + ")" : ""),
                cls.requirementLevel(),
                cls.applicability(),
                LogicalOperator.NONE,
                0,
                ComparisonOperator.GTE,
                duration.rawText(),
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
                extensionNote,
                cls.clauseNumber(),
                status,
                cls.confidence(),
                text,
                extensionNote,
                context.sourceReference(),
                valueDraft,
                List.of()
        );
    }

    private BidConditionCandidate extractScheduleCondition(
            String text,
            String lower,
            BidConditionCategory category,
            SubmissionDateType dateType,
            String title,
            ClassificationResult cls,
            ClauseContext context) {
        DateInterpretation parsedDate = dateService.parseDate(text);
        String venue = category == BidConditionCategory.PRE_BID ? extractPatternMatch(VENUE_PATTERN, text) : null;
        BidConditionStatus status = parsedDate.parsed() ? BidConditionStatus.EXTRACTED : BidConditionStatus.REQUIRES_REVIEW;

        // Share logical key between SUBMISSION_DEADLINE and REVISED_SUBMISSION_DEADLINE so corrigendum supersedes original deadline!
        String logicalKey = (dateType == SubmissionDateType.SUBMISSION_DEADLINE
                || dateType == SubmissionDateType.REVISED_SUBMISSION_DEADLINE)
                ? "SUBMISSION_DEADLINE::MAIN"
                : category.name() + "::" + dateType.name();

        String normDisplay = parsedDate.parsed() ? parsedDate.normalizedIsoText() : "DATE_NOT_PARSED";
        ExtractedConditionValueDraft valueDraft = new ExtractedConditionValueDraft(
                parsedDate.rawDateText() != null ? parsedDate.rawDateText() : text,
                normDisplay,
                null,
                parsedDate.explicitTimezone(),
                parsedDate.explicitTimezone(),
                parsedDate.parsed() ? ExtractionValueStatus.EXTRACTED : ExtractionValueStatus.AMBIGUOUS,
                context.precedenceRank(),
                context.corrigendumId(),
                cls.confidence(),
                context.sourceReference(),
                text,
                parsedDate.explicitTimezone() == null && parsedDate.parsed()
                        ? "No explicit timezone stated in source text"
                        : null
        );

        String summary = title + ": " + normDisplay
                + (parsedDate.explicitTimezone() != null ? " (TZ: " + parsedDate.explicitTimezone() + ")" : "")
                + (venue != null ? " | Venue: " + venue : "");

        return new BidConditionCandidate(
                logicalKey,
                category,
                dateType.name(),
                title,
                text,
                summary,
                cls.requirementLevel(),
                cls.applicability(),
                LogicalOperator.NONE,
                0,
                ComparisonOperator.LTE,
                parsedDate.rawDateText(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                dateType,
                parsedDate.normalizedIsoText(),
                venue,
                null,
                null,
                cls.clauseNumber(),
                status,
                cls.confidence(),
                text,
                venue != null ? "Venue: " + venue : null,
                context.sourceReference(),
                valueDraft,
                List.of()
        );
    }

    private SubmissionDateType classifyDateType(String lower, ClauseContext context) {
        if (lower.contains("technical bid opening") || lower.contains("opening of technical")) {
            return SubmissionDateType.TECHNICAL_BID_OPENING;
        }
        if (lower.contains("financial bid opening") || lower.contains("price bid opening") || lower.contains("opening of financial")) {
            return SubmissionDateType.FINANCIAL_BID_OPENING;
        }
        if (lower.contains("start date") || lower.contains("commencement of bid submission")) {
            return SubmissionDateType.SUBMISSION_START;
        }
        if (lower.contains("clarification")) {
            return SubmissionDateType.CLARIFICATION_DEADLINE;
        }
        if (lower.contains("pre-bid") || lower.contains("pre bid")) {
            return SubmissionDateType.PRE_BID_MEETING;
        }
        if (context.documentRole() == DocumentRole.CORRIGENDUM
                || lower.contains("revised") || lower.contains("extended")) {
            return SubmissionDateType.REVISED_SUBMISSION_DEADLINE;
        }
        return SubmissionDateType.SUBMISSION_DEADLINE;
    }

    private String labelForDateType(SubmissionDateType type) {
        return switch (type) {
            case SUBMISSION_START -> "Bid Submission Start Date";
            case SUBMISSION_DEADLINE -> "Bid Submission Deadline";
            case REVISED_SUBMISSION_DEADLINE -> "Revised Bid Submission Deadline";
            case TECHNICAL_BID_OPENING -> "Technical Bid Opening Date";
            case FINANCIAL_BID_OPENING -> "Financial Bid Opening Date";
            case PRE_BID_MEETING -> "Pre-Bid Meeting";
            case CLARIFICATION_DEADLINE -> "Clarification Submission Deadline";
            case PAYMENT_DEADLINE -> "Fee / EMD Payment Deadline";
        };
    }

    private String extractPaymentMethods(String lower) {
        List<String> modes = new ArrayList<>();
        if (lower.contains("bank guarantee") || lower.contains("bg")) {
            modes.add("Bank Guarantee");
        }
        if (lower.contains("demand draft") || lower.contains("dd")) {
            modes.add("Demand Draft");
        }
        if (lower.contains("rtgs")) {
            modes.add("RTGS");
        }
        if (lower.contains("neft")) {
            modes.add("NEFT");
        }
        if (lower.contains("online") || lower.contains("e-payment") || lower.contains("net banking")) {
            modes.add("Online e-Payment");
        }
        if (lower.contains("fdr") || lower.contains("fixed deposit")) {
            modes.add("FDR");
        }
        return modes.isEmpty() ? null : String.join(", ", modes);
    }

    private String extractPatternMatch(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(0).trim() : null;
    }
}

package com.analyzertensor.tis.extraction.bid;

import com.analyzertensor.tis.classification.PrecedenceRankResolver;
import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.LogicalOperator;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.extraction.bid.BidEligibilityExtractionService.ExtractionDraftBatch;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.BidConditionCandidate;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.DocumentRequirementCandidate;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.ExtractedConditionValueDraft;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.PendingBidWarning;
import com.analyzertensor.tis.persistence.entity.AmendmentItemEntity;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Validates extracted bid conditions, merges logical conditions across documents,
 * resolves precedence via Phase 5 {@link PrecedenceRankResolver} & amendments without deleting
 * historical values, detects deadline/amount conflicts, and records validation warnings.
 */
@Service
public class BidConditionValidationService {

    private static final BigDecimal LOW_CONFIDENCE_THRESHOLD = new BigDecimal("0.6500");

    private final PrecedenceRankResolver rankResolver;

    public BidConditionValidationService(PrecedenceRankResolver rankResolver) {
        this.rankResolver = rankResolver;
    }

    public ValidatedBidExtraction validateAndResolve(
            ExtractionDraftBatch batch,
            List<AmendmentItemEntity> phase5DeadlineAmendments,
            boolean hasUsableContent) {
        List<PendingBidWarning> warnings = new ArrayList<>();

        if (!hasUsableContent) {
            warnings.add(new PendingBidWarning(
                    WarningSeverity.WARNING,
                    WarningType.NO_USABLE_CONTENT,
                    null,
                    "No usable processed content segments were available for bid condition extraction.",
                    null,
                    null,
                    null
            ));
            return new ValidatedBidExtraction(List.of(), List.of(), warnings);
        }

        // Group condition candidates by logicalKey so cross-document values and corrigendum overrides correlate!
        Map<String, List<BidConditionCandidate>> grouped = new LinkedHashMap<>();
        for (BidConditionCandidate candidate : batch.conditionCandidates()) {
            grouped.computeIfAbsent(candidate.logicalKey(), k -> new ArrayList<>()).add(candidate);
        }

        List<ResolvedBidCondition> resolvedConditions = new ArrayList<>();
        int condCounter = 1;
        for (Map.Entry<String, List<BidConditionCandidate>> entry : grouped.entrySet()) {
            List<BidConditionCandidate> variants = entry.getValue();
            String conditionCode = String.format("COND-%03d", condCounter++);
            resolvedConditions.add(resolveLogicalGroup(
                    conditionCode, variants, phase5DeadlineAmendments, warnings));
        }

        // Deduplicate document requirements by normalized document name while preserving highest-authority entry
        Map<String, DocumentRequirementCandidate> docReqMap = new LinkedHashMap<>();
        for (DocumentRequirementCandidate docReq : batch.documentRequirements()) {
            String key = docReq.documentName().toLowerCase(Locale.ROOT);
            docReqMap.merge(key, docReq, (existing, incoming) -> {
                if (existing.requirementLevel() == incoming.requirementLevel()) {
                    return existing;
                }
                // Prefer MANDATORY / CONDITIONAL over NOT_STATED / OPTIONAL if stated explicitly with higher authority
                return existing.confidence().compareTo(incoming.confidence()) >= 0 ? existing : incoming;
            });
        }

        List<ResolvedDocumentRequirement> resolvedDocReqs = new ArrayList<>();
        int docCounter = 1;
        for (DocumentRequirementCandidate req : docReqMap.values()) {
            resolvedDocReqs.add(new ResolvedDocumentRequirement(
                    String.format("DOCREQ-%03d", docCounter++),
                    req
            ));
        }

        return new ValidatedBidExtraction(resolvedConditions, resolvedDocReqs, warnings);
    }

    private ResolvedBidCondition resolveLogicalGroup(
            String conditionCode,
            List<BidConditionCandidate> variants,
            List<AmendmentItemEntity> phase5DeadlineAmendments,
            List<PendingBidWarning> warnings) {
        // Order candidates by document precedence rank (lowest int = highest rank; rank 1 CORRIGENDUM beats all)
        List<BidConditionCandidate> sorted = variants.stream()
                .sorted(Comparator.comparing(
                        c -> c.valueDraft().precedenceRank(),
                        rankResolver.precedenceComparator()))
                .toList();

        BidConditionCandidate top = sorted.get(0);
        Short topRank = top.valueDraft().precedenceRank();

        List<BidConditionCandidate> topRankVariants = sorted.stream()
                .filter(c -> rankResolver.comparePrecedence(c.valueDraft().precedenceRank(), topRank) == 0)
                .toList();

        // Check whether equal-precedence variants disagree on normalized value!
        Set<String> distinctTopValues = new LinkedHashSet<>();
        for (BidConditionCandidate c : topRankVariants) {
            String key = normalizedComparisonKey(c.valueDraft());
            if (key != null && !key.isBlank()) {
                distinctTopValues.add(key);
            }
        }

        boolean equalPrecedenceConflict = distinctTopValues.size() > 1;
        BidConditionStatus finalStatus = top.extractionStatus();
        if (equalPrecedenceConflict) {
            finalStatus = BidConditionStatus.CONFLICTING;
            WarningType wt = (top.category() == BidConditionCategory.SUBMISSION_DEADLINE
                    || top.category() == BidConditionCategory.PRE_BID
                    || top.category() == BidConditionCategory.CLARIFICATION)
                    ? WarningType.CONFLICTING_DEADLINE
                    : WarningType.EQUAL_PRECEDENCE_CONFLICT;
            warnings.add(new PendingBidWarning(
                    WarningSeverity.CRITICAL,
                    wt,
                    null,
                    "Conflicting equal-precedence requirements for '" + top.title() + "': "
                            + String.join(" vs ", distinctTopValues),
                    null,
                    topRankVariants.get(0).primarySourceReference(),
                    topRankVariants.get(1).primarySourceReference()
            ));
        } else if (finalStatus == BidConditionStatus.REQUIRES_REVIEW || finalStatus == BidConditionStatus.AMBIGUOUS) {
            warnings.add(new PendingBidWarning(
                    WarningSeverity.WARNING,
                    top.logicalOperator() != LogicalOperator.NONE && top.children().size() < 2
                            ? WarningType.INCOMPLETE_COMPOUND_CONDITION
                            : WarningType.REQUIRES_MANUAL_REVIEW,
                    null,
                    "Bid condition '" + top.title() + "' requires review: "
                            + (top.interpretationNotes() != null ? top.interpretationNotes() : top.originalText()),
                    null,
                    top.primarySourceReference(),
                    null
            ));
        } else if (top.confidence() != null && top.confidence().compareTo(LOW_CONFIDENCE_THRESHOLD) < 0) {
            finalStatus = BidConditionStatus.LOW_CONFIDENCE;
            warnings.add(new PendingBidWarning(
                    WarningSeverity.WARNING,
                    WarningType.LOW_CONFIDENCE_EXTRACTION,
                    null,
                    "Low confidence bid condition extraction for '" + top.title() + "'.",
                    null,
                    top.primarySourceReference(),
                    null
            ));
        }

        // Build historical ExtractedConditionValue list preserving EVERY extracted value!
        List<ResolvedConditionValue> valueHistory = new ArrayList<>();
        String winningKey = normalizedComparisonKey(top.valueDraft());
        int winningIndex = 0;
        Integer firstSupersededIdx = null;
        for (int j = 0; j < sorted.size(); j++) {
            String candidateKey = normalizedComparisonKey(sorted.get(j).valueDraft());
            if (!equalPrecedenceConflict && winningKey != null && !winningKey.equals(candidateKey)) {
                firstSupersededIdx = j;
                break;
            }
        }

        for (int i = 0; i < sorted.size(); i++) {
            BidConditionCandidate variant = sorted.get(i);
            ExtractedConditionValueDraft vd = variant.valueDraft();
            ResolutionState resState;
            Integer supersedesIndex = null;
            if (equalPrecedenceConflict) {
                resState = ResolutionState.CONFLICTING;
            } else if (i == winningIndex) {
                resState = ResolutionState.EFFECTIVE;
                supersedesIndex = firstSupersededIdx;
            } else if (winningKey != null && winningKey.equals(normalizedComparisonKey(vd))) {
                resState = ResolutionState.EFFECTIVE;
            } else {
                resState = ResolutionState.SUPERSEDED;
            }
            valueHistory.add(new ResolvedConditionValue(vd, resState, supersedesIndex, i == winningIndex));
        }

        // Also check if Phase 5 resolution already captured a deadline extension amendment not re-parsed above
        BidConditionCandidate effectiveTop = top;
        if (top.category() == BidConditionCategory.SUBMISSION_DEADLINE
                && !phase5DeadlineAmendments.isEmpty()
                && top.valueDraft().corrigendumId() == null) {
            AmendmentItemEntity latestExt = phase5DeadlineAmendments.get(phase5DeadlineAmendments.size() - 1);
            String extVal = latestExt.getRevisedRawValue() != null
                    ? latestExt.getRevisedRawValue()
                    : latestExt.getOriginalTextExcerpt();
            ExtractedConditionValueDraft corrDraft = new ExtractedConditionValueDraft(
                    extVal,
                    extVal,
                    null,
                    null,
                    null,
                    ExtractionValueStatus.EXTRACTED,
                    (short) 1,
                    latestExt.getCorrigendum().getId(),
                    new BigDecimal("0.9300"),
                    latestExt.getSourceReference(),
                    latestExt.getOriginalTextExcerpt(),
                    "Reused Phase 5 EXTENDS_DEADLINE amendment"
            );
            // Demote prior effective baseline value to SUPERSEDED without deleting it!
            for (int i = 0; i < valueHistory.size(); i++) {
                ResolvedConditionValue existing = valueHistory.get(i);
                valueHistory.set(i, new ResolvedConditionValue(
                        existing.draft(), ResolutionState.SUPERSEDED, null, false));
            }
            Integer supersededIdxAfterInsert = valueHistory.isEmpty() ? null : 1;
            valueHistory.add(0, new ResolvedConditionValue(corrDraft, ResolutionState.EFFECTIVE, supersededIdxAfterInsert, true));
            effectiveTop = new BidConditionCandidate(
                    top.logicalKey(), top.category(), "REVISED_SUBMISSION_DEADLINE",
                    "Revised Bid Submission Deadline", top.originalText(),
                    "Revised Bid Submission Deadline: " + extVal,
                    top.requirementLevel(), top.applicability(), top.logicalOperator(), top.groupOrder(),
                    top.thresholdOperator(), extVal, top.amountNumeric(), top.currencyCode(), top.normalizedAmount(),
                    top.percentageValue(), top.durationValue(), top.durationUnit(), top.requiredCount(),
                    top.financialYearRange(), com.analyzertensor.tis.common.enums.SubmissionDateType.REVISED_SUBMISSION_DEADLINE,
                    extVal, top.locationText(), top.paymentMethods(), top.exceptionsExemptions(),
                    top.clauseNumber(), BidConditionStatus.EXTRACTED, top.confidence(), top.evidenceText(),
                    "Amended via Phase 5 EXTENDS_DEADLINE", top.primarySourceReference(), corrDraft, top.children()
            );
        }

        List<ResolvedBidCondition> childResolved = new ArrayList<>();
        int childIdx = 1;
        for (BidConditionCandidate child : effectiveTop.children()) {
            String childCode = conditionCode + "." + childIdx++;
            ResolvedConditionValue childVal = new ResolvedConditionValue(
                    child.valueDraft(),
                    ResolutionState.EFFECTIVE,
                    null,
                    true
            );
            childResolved.add(new ResolvedBidCondition(childCode, child, List.of(childVal), List.of()));
        }

        BidConditionCandidate normalizedTop = finalStatus == effectiveTop.extractionStatus()
                ? effectiveTop
                : effectiveTop.withStatusAndNotes(finalStatus, null);

        return new ResolvedBidCondition(conditionCode, normalizedTop, valueHistory, childResolved);
    }

    private String normalizedComparisonKey(ExtractedConditionValueDraft vd) {
        if (vd == null) {
            return null;
        }
        if (vd.normalizedNumeric() != null) {
            String num = vd.normalizedNumeric().stripTrailingZeros().toPlainString();
            String unit = vd.unitNormalized() == null ? "" : vd.unitNormalized().toLowerCase(Locale.ROOT);
            return num + "|" + unit;
        }
        return vd.normalizedValue() == null ? "" : vd.normalizedValue().trim().toLowerCase(Locale.ROOT);
    }

    public record ResolvedConditionValue(
            ExtractedConditionValueDraft draft,
            ResolutionState resolutionState,
            Integer supersedesHistoryIndex,
            boolean primaryEffective) {
    }

    public record ResolvedBidCondition(
            String conditionCode,
            BidConditionCandidate candidate,
            List<ResolvedConditionValue> valueHistory,
            List<ResolvedBidCondition> children) {
    }

    public record ResolvedDocumentRequirement(
            String requirementCode,
            DocumentRequirementCandidate candidate) {
    }

    public record ValidatedBidExtraction(
            List<ResolvedBidCondition> conditions,
            List<ResolvedDocumentRequirement> documentRequirements,
            List<PendingBidWarning> warnings) {
    }
}

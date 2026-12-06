package com.analyzertensor.tis.corrigendum;

import com.analyzertensor.tis.classification.PrecedenceRankResolver;
import com.analyzertensor.tis.common.enums.AmendmentAction;
import com.analyzertensor.tis.common.enums.AmendmentAssociationStatus;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.ParameterGroup;
import com.analyzertensor.tis.common.enums.ResolutionDecisionStatus;
import com.analyzertensor.tis.common.enums.ResolutionRule;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.corrigendum.AmendmentAssociationService.AmendmentDraft;
import com.analyzertensor.tis.corrigendum.CorrigendumIdentificationService.PendingResolutionWarning;
import com.analyzertensor.tis.extraction.pump.ParameterAliasRegistry;
import com.analyzertensor.tis.extraction.pump.ParameterAliasRegistry.CanonicalParameter;
import com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionService;
import com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionService.QuantityInterpretation;
import com.analyzertensor.tis.normalization.UnitNormalizationService;
import com.analyzertensor.tis.normalization.UnitNormalizationService.NormalizedParameterValue;
import com.analyzertensor.tis.persistence.entity.AmendmentItemEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.entity.ResolutionDecisionEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Resolves effective tender requirements across multi-document evidence, contractual
 * precedence hierarchy (ranks 1–8), corrigenda/addenda chains, clarifications, and
 * explicit withdrawals while preserving full immutable history.
 */
@Service
public class PrecedenceResolutionService {

    private final PrecedenceRankResolver rankResolver;
    private final UnitNormalizationService unitNormalizationService;
    private final PumpQuantityExtractionService quantityExtractionService;
    private final ParameterAliasRegistry aliasRegistry;
    private final ObjectMapper objectMapper;

    public PrecedenceResolutionService(
            PrecedenceRankResolver rankResolver,
            UnitNormalizationService unitNormalizationService,
            PumpQuantityExtractionService quantityExtractionService,
            ParameterAliasRegistry aliasRegistry,
            ObjectMapper objectMapper) {
        this.rankResolver = rankResolver;
        this.unitNormalizationService = unitNormalizationService;
        this.quantityExtractionService = quantityExtractionService;
        this.aliasRegistry = aliasRegistry;
        this.objectMapper = objectMapper;
    }

    public ResolutionOutcome resolve(
            TenderEntity tender,
            List<PumpRequirementEntity> pumps,
            List<PumpParameterEntity> parameters,
            List<ExtractedValueEntity> existingValues,
            List<AmendmentDraft> amendmentDrafts) {
        List<ExtractedValueEntity> newlyCreatedValues = new ArrayList<>();
        List<PumpParameterEntity> newlyCreatedParameters = new ArrayList<>();
        List<ResolutionDecisionEntity> decisions = new ArrayList<>();
        List<PendingResolutionWarning> warnings = new ArrayList<>();
        Instant now = Instant.now();

        Map<UUID, PumpRequirementEntity> pumpById = new LinkedHashMap<>();
        for (PumpRequirementEntity p : pumps) {
            pumpById.put(p.getId(), p);
        }

        Map<UUID, PumpParameterEntity> paramById = new LinkedHashMap<>();
        Map<String, PumpParameterEntity> paramByPumpAndName = new LinkedHashMap<>();
        for (PumpParameterEntity param : parameters) {
            paramById.put(param.getId(), param);
            paramByPumpAndName.put(paramKey(param.getPumpRequirement().getId(), param.getParameterName()), param);
        }

        // Index baseline ExtractedValue records by logical key.
        Map<LogicalTargetKey, List<ExtractedValueEntity>> valuesByKey = new LinkedHashMap<>();
        for (PumpParameterEntity param : parameters) {
            valuesByKey.computeIfAbsent(
                    new LogicalTargetKey(ExtractedValueTargetType.PUMP_PARAMETER, param.getId()),
                    k -> new ArrayList<>());
        }
        for (PumpRequirementEntity pump : pumps) {
            valuesByKey.computeIfAbsent(
                    new LogicalTargetKey(ExtractedValueTargetType.PUMP_QUANTITY, pump.getId()),
                    k -> new ArrayList<>());
        }
        for (ExtractedValueEntity val : existingValues) {
            if (val.getTargetType() == ExtractedValueTargetType.PUMP_PARAMETER
                    || val.getTargetType() == ExtractedValueTargetType.PUMP_QUANTITY
                    || val.getTargetType() == ExtractedValueTargetType.PUMP_REQUIREMENT) {
                valuesByKey.computeIfAbsent(
                        new LogicalTargetKey(val.getTargetType(), val.getTargetId()),
                        k -> new ArrayList<>()).add(val);
            }
        }

        // Group matched amendments by logical key; keep unmatched/ambiguous for audit decisions.
        Map<LogicalTargetKey, List<AmendmentDraft>> matchedAmendmentsByKey = new LinkedHashMap<>();
        List<AmendmentDraft> unresolvedAmendments = new ArrayList<>();

        for (AmendmentDraft draft : amendmentDrafts) {
            AmendmentItemEntity item = draft.entity();
            if (item.getAssociationStatus() == AmendmentAssociationStatus.AMBIGUOUS
                    || item.getAssociationStatus() == AmendmentAssociationStatus.UNMATCHED) {
                unresolvedAmendments.add(draft);
                continue;
            }
            if (item.getTargetType() == ExtractedValueTargetType.TENDER_METADATA) {
                if (item.getAmendmentAction() == AmendmentAction.EXTENDS_DEADLINE) {
                    decisions.add(buildMetadataDecision(tender, item, now));
                }
                continue;
            }
            UUID resolvedTargetId = item.getTargetId();
            if (item.getTargetType() == ExtractedValueTargetType.PUMP_PARAMETER
                    && resolvedTargetId != null
                    && !paramById.containsKey(resolvedTargetId)
                    && pumpById.containsKey(resolvedTargetId)
                    && item.getTargetParameterName() != null) {
                // Amendment targets a parameter not yet materialized on this pump: materialize it cleanly.
                PumpRequirementEntity pump = pumpById.get(resolvedTargetId);
                String key = paramKey(pump.getId(), item.getTargetParameterName());
                PumpParameterEntity createdParam = paramByPumpAndName.get(key);
                if (createdParam == null) {
                    CanonicalParameter canonical = aliasRegistry.resolve(item.getTargetParameterName());
                    createdParam = new PumpParameterEntity(
                            UUID.randomUUID(),
                            pump,
                            canonical.group() != null ? canonical.group() : ParameterGroup.ADDITIONAL,
                            canonical.canonicalName(),
                            canonical.displayLabel(),
                            null,
                            ExtractionValueStatus.NOT_STATED
                    );
                    paramById.put(createdParam.getId(), createdParam);
                    paramByPumpAndName.put(key, createdParam);
                    newlyCreatedParameters.add(createdParam);
                }
                resolvedTargetId = createdParam.getId();
                item.setTargetId(resolvedTargetId);
            }

            if (resolvedTargetId == null) {
                unresolvedAmendments.add(draft);
                continue;
            }

            LogicalTargetKey targetKey = new LogicalTargetKey(item.getTargetType(), resolvedTargetId);
            matchedAmendmentsByKey.computeIfAbsent(targetKey, k -> new ArrayList<>()).add(draft);
            valuesByKey.computeIfAbsent(targetKey, k -> new ArrayList<>());
        }

        // Resolve each logical requirement target.
        for (Map.Entry<LogicalTargetKey, List<ExtractedValueEntity>> entry : valuesByKey.entrySet()) {
            LogicalTargetKey key = entry.getKey();
            List<ExtractedValueEntity> baselineValues = entry.getValue();
            List<AmendmentDraft> targetAmendments = matchedAmendmentsByKey.getOrDefault(key, List.of());

            if (baselineValues.isEmpty() && targetAmendments.isEmpty()) {
                continue;
            }

            String label = buildRequirementLabel(key, pumpById, paramById);
            ResolutionDecisionEntity decision = resolveTarget(
                    tender,
                    key,
                    label,
                    baselineValues,
                    targetAmendments,
                    pumpById,
                    paramById,
                    newlyCreatedValues,
                    warnings,
                    now
            );
            if (decision != null) {
                decisions.add(decision);
            }
        }

        // Record audit decisions for unresolved / ambiguous amendments so operators have full visibility.
        for (AmendmentDraft unresolved : unresolvedAmendments) {
            AmendmentItemEntity item = unresolved.entity();
            if (item.getAssociationStatus() == AmendmentAssociationStatus.AMBIGUOUS) {
                UUID fallbackTargetId = item.getTargetId() != null
                        ? item.getTargetId()
                        : item.getCorrigendum().getId();
                decisions.add(new ResolutionDecisionEntity(
                        UUID.randomUUID(),
                        tender,
                        item.getTargetType() != null ? item.getTargetType() : ExtractedValueTargetType.PUMP_REQUIREMENT,
                        fallbackTargetId,
                        "Ambiguous Amendment (" + safeLabel(item.getCorrigendum().getTitle()) + ")",
                        ResolutionDecisionStatus.AMBIGUOUS,
                        ResolutionRule.AMBIGUOUS_AMENDMENT,
                        null,
                        null,
                        "[]",
                        "CORRIGENDUM (rank 1) - target pump/parameter could not be disambiguated",
                        "Ambiguous amendment clause left original requirements unchanged",
                        item.getAssociationEvidence() + ": " + safeLabel(item.getOriginalTextExcerpt()),
                        item.getOriginalTextExcerpt(),
                        now
                ));
            }
        }

        return new ResolutionOutcome(
                newlyCreatedParameters,
                newlyCreatedValues,
                decisions,
                warnings
        );
    }

    private ResolutionDecisionEntity resolveTarget(
            TenderEntity tender,
            LogicalTargetKey key,
            String label,
            List<ExtractedValueEntity> baselineValues,
            List<AmendmentDraft> targetAmendments,
            Map<UUID, PumpRequirementEntity> pumpById,
            Map<UUID, PumpParameterEntity> paramById,
            List<ExtractedValueEntity> newlyCreatedValues,
            List<PendingResolutionWarning> warnings,
            Instant now) {
        // Guard against existing supersession cycles in baseline ledger.
        if (hasSupersessionCycle(baselineValues)) {
            for (ExtractedValueEntity val : baselineValues) {
                val.setResolutionState(ResolutionState.CONFLICTING);
            }
            markTargetConflicting(key, pumpById, paramById);
            warnings.add(new PendingResolutionWarning(
                    WarningSeverity.CRITICAL,
                    WarningType.SUPERSESSION_CYCLE,
                    key.targetType(),
                    key.targetId(),
                    "Cyclic supersession reference detected for " + label + "; manual resolution required.",
                    null,
                    baselineValues.get(0).getSourceReference(),
                    baselineValues.size() > 1 ? baselineValues.get(1).getSourceReference() : null
            ));
            return new ResolutionDecisionEntity(
                    UUID.randomUUID(),
                    tender,
                    key.targetType(),
                    key.targetId(),
                    label,
                    ResolutionDecisionStatus.CONFLICTING,
                    ResolutionRule.SUPERSESSION_CYCLE_BLOCKED,
                    null,
                    null,
                    toJsonIds(baselineValues),
                    "Blocked due to cyclic supersedes_value_id chain",
                    "Cycle detected",
                    "Detected cyclic supersession chain in extracted_values; all candidate evidence preserved without selecting an automatic winner.",
                    null,
                    now
            );
        }

        // Separate amendments by type, ordered chronologically by corrigendum sequence.
        List<AmendmentDraft> sortedAmendments = targetAmendments.stream()
                .sorted(Comparator.comparingInt(d -> d.entity().getCorrigendum().getSequenceOrder()))
                .toList();

        List<AmendmentDraft> conflictingAmendments = sortedAmendments.stream()
                .filter(d -> d.entity().getAssociationStatus() == AmendmentAssociationStatus.CONFLICTING)
                .toList();
        if (!conflictingAmendments.isEmpty()) {
            for (ExtractedValueEntity val : baselineValues) {
                val.setResolutionState(ResolutionState.CONFLICTING);
            }
            markTargetConflicting(key, pumpById, paramById);
            return new ResolutionDecisionEntity(
                    UUID.randomUUID(),
                    tender,
                    key.targetType(),
                    key.targetId(),
                    label,
                    ResolutionDecisionStatus.CONFLICTING,
                    ResolutionRule.CONTRADICTORY_AMENDMENT_CONFLICT,
                    null,
                    findPreviousEffectiveId(baselineValues),
                    toJsonIds(baselineValues),
                    "CORRIGENDUM (rank 1) contains internal contradiction",
                    "Contradictory amendments inside corrigendum",
                    "Amendment items contradict each other for " + label + "; original values preserved without overwriting.",
                    null,
                    now
            );
        }

        List<AmendmentDraft> clarifications = sortedAmendments.stream()
                .filter(d -> d.entity().getAmendmentAction() == AmendmentAction.CLARIFIES_REQUIREMENT)
                .toList();
        List<AmendmentDraft> modifyingAmendments = sortedAmendments.stream()
                .filter(d -> d.entity().getAmendmentAction() != AmendmentAction.CLARIFIES_REQUIREMENT)
                .toList();

        // Check for conflicting modifying amendments in the same corrigendum sequence step.
        if (hasEqualSequenceCorrigendumConflict(modifyingAmendments)) {
            for (ExtractedValueEntity val : baselineValues) {
                val.setResolutionState(ResolutionState.CONFLICTING);
            }
            markTargetConflicting(key, pumpById, paramById);
            AmendmentItemEntity first = modifyingAmendments.get(0).entity();
            AmendmentItemEntity second = modifyingAmendments.get(1).entity();
            warnings.add(new PendingResolutionWarning(
                    WarningSeverity.CRITICAL,
                    WarningType.CORRIGENDUM_CONFLICT,
                    key.targetType(),
                    key.targetId(),
                    "Conflicting amendments from same corrigendum precedence level for " + label + ".",
                    null,
                    first.getSourceReference(),
                    second.getSourceReference()
            ));
            return new ResolutionDecisionEntity(
                    UUID.randomUUID(),
                    tender,
                    key.targetType(),
                    key.targetId(),
                    label,
                    ResolutionDecisionStatus.CONFLICTING,
                    ResolutionRule.EQUAL_PRECEDENCE_CONFLICT,
                    null,
                    findPreviousEffectiveId(baselineValues),
                    toJsonIds(baselineValues),
                    "Equal corrigendum sequence conflict",
                    "Conflicting amendment values at same corrigendum order",
                    "Two amendments at the same corrigendum sequence provide conflicting values for " + label + ".",
                    null,
                    now
            );
        }

        // First compute baseline resolution (non-amendment + any pre-existing values).
        // Separate pre-existing baseline values extracted from non-corrigendum docs vs already-extracted corrigendum doc values.
        UUID previousEffectiveId = findPreviousEffectiveId(baselineValues);

        if (!modifyingAmendments.isEmpty()) {
            return applyModifyingAmendments(
                    tender,
                    key,
                    label,
                    baselineValues,
                    modifyingAmendments,
                    clarifications,
                    previousEffectiveId,
                    pumpById,
                    paramById,
                    newlyCreatedValues,
                    warnings,
                    now
            );
        }

        // No modifying amendments -> resolve among baselineValues via contractual precedence hierarchy.
        return resolveBaselineOnly(
                tender,
                key,
                label,
                baselineValues,
                clarifications,
                previousEffectiveId,
                pumpById,
                paramById,
                warnings,
                now
        );
    }

    private ResolutionDecisionEntity applyModifyingAmendments(
            TenderEntity tender,
            LogicalTargetKey key,
            String label,
            List<ExtractedValueEntity> baselineValues,
            List<AmendmentDraft> modifyingAmendments,
            List<AmendmentDraft> clarifications,
            UUID previousEffectiveId,
            Map<UUID, PumpRequirementEntity> pumpById,
            Map<UUID, PumpParameterEntity> paramById,
            List<ExtractedValueEntity> newlyCreatedValues,
            List<PendingResolutionWarning> warnings,
            Instant now) {
        // Materialize or reuse ExtractedValueEntity for each modifying amendment in chronological sequence.
        List<ExtractedValueEntity> allCandidateValues = new ArrayList<>(baselineValues);
        ExtractedValueEntity bestBaseline = selectBestBaselineCandidate(baselineValues);

        ExtractedValueEntity previousChainValue = bestBaseline;
        for (ExtractedValueEntity base : baselineValues) {
            base.setResolutionState(ResolutionState.SUPERSEDED);
        }

        ExtractedValueEntity latestAmendmentValue = null;
        AmendmentDraft latestAmendmentDraft = null;
        List<String> chainSteps = new ArrayList<>();

        for (AmendmentDraft draft : modifyingAmendments) {
            AmendmentItemEntity item = draft.entity();
            UUID corrDocId = item.getCorrigendum().getDocument().getId();

            // Check if Phase 4 already extracted an identical value from this exact corrigendum document.
            ExtractedValueEntity existingFromSameCorrDoc = findMatchingValueFromDocument(
                    baselineValues, corrDocId, item.getRevisedNormalizedValue(), item.getRevisedRawValue());

            ExtractedValueEntity amendmentVal;
            if (existingFromSameCorrDoc != null) {
                amendmentVal = existingFromSameCorrDoc;
                amendmentVal.setCorrigendumId(item.getCorrigendum().getId());
                amendmentVal.setPrecedenceRank((short) 1);
            } else {
                amendmentVal = createAmendmentExtractedValue(tender, key, item);
                newlyCreatedValues.add(amendmentVal);
                allCandidateValues.add(amendmentVal);
                item.setGeneratedValueId(amendmentVal.getId());
            }

            if (previousChainValue != null && !previousChainValue.getId().equals(amendmentVal.getId())) {
                validateTransition(previousChainValue.getResolutionState(), ResolutionState.SUPERSEDED);
                previousChainValue.setResolutionState(ResolutionState.SUPERSEDED);
                amendmentVal.setSupersedesValueId(previousChainValue.getId());
            }

            if (item.getAmendmentAction() == AmendmentAction.WITHDRAWS_REQUIREMENT) {
                amendmentVal.setResolutionState(ResolutionState.WITHDRAWN);
                chainSteps.add(corrigendumRef(item) + " WITHDRAWN");
            } else {
                amendmentVal.setResolutionState(ResolutionState.SUPERSEDED); // tentatively superseded until loop ends
                chainSteps.add(corrigendumRef(item) + " -> " + amendmentVal.getNormalizedValue());
            }

            previousChainValue = amendmentVal;
            latestAmendmentValue = amendmentVal;
            latestAmendmentDraft = draft;
        }

        if (latestAmendmentValue == null) {
            return null;
        }

        boolean withdrawn = latestAmendmentDraft.entity().getAmendmentAction() == AmendmentAction.WITHDRAWS_REQUIREMENT;
        if (withdrawn) {
            latestAmendmentValue.setResolutionState(ResolutionState.WITHDRAWN);
            applyEffectiveTargetWithdrawal(key, latestAmendmentValue, pumpById, paramById);
            warnings.add(new PendingResolutionWarning(
                    WarningSeverity.WARNING,
                    WarningType.WITHDRAWN_REQUIREMENT,
                    key.targetType(),
                    key.targetId(),
                    "Requirement '" + label + "' was explicitly withdrawn by "
                            + corrigendumRef(latestAmendmentDraft.entity()) + "; historical evidence preserved.",
                    null,
                    latestAmendmentDraft.entity().getSourceReference(),
                    bestBaseline != null ? bestBaseline.getSourceReference() : null
            ));
            return new ResolutionDecisionEntity(
                    UUID.randomUUID(),
                    tender,
                    key.targetType(),
                    key.targetId(),
                    label,
                    ResolutionDecisionStatus.WITHDRAWN,
                    ResolutionRule.EXPLICIT_WITHDRAWAL,
                    latestAmendmentValue.getId(),
                    bestBaseline != null ? bestBaseline.getId() : previousEffectiveId,
                    toJsonIds(allCandidateValues),
                    buildPrecedenceComparison(allCandidateValues),
                    String.join(" -> ", chainSteps),
                    "Requirement explicitly withdrawn by " + corrigendumRef(latestAmendmentDraft.entity())
                            + " (rank 1). Original extracted values retained in history.",
                    formatClarifications(clarifications),
                    now
            );
        }

        // Effective amended value wins!
        latestAmendmentValue.setResolutionState(ResolutionState.EFFECTIVE);
        if (!clarifications.isEmpty()) {
            latestAmendmentValue.setInterpretationNotes(appendNotes(
                    latestAmendmentValue.getInterpretationNotes(),
                    "Clarifications: " + formatClarifications(clarifications)));
        }
        applyEffectiveTargetUpdate(key, latestAmendmentValue, pumpById, paramById);

        String comparison = buildPrecedenceComparison(allCandidateValues);
        String relation = String.join(" -> ", chainSteps)
                + (clarifications.isEmpty() ? "" : " (+ clarification context)");
        String explanation = corrigendumRef(latestAmendmentDraft.entity())
                + " (CORRIGENDUM rank 1) supersedes "
                + (bestBaseline != null
                ? rankResolver.describeRank(
                        sourceRoleOf(bestBaseline),
                        bestBaseline.getPrecedenceRank())
                        + " value '" + bestBaseline.getRawValue() + "'"
                : "prior requirements")
                + " with effective value '" + latestAmendmentValue.getRawValue() + "'.";

        return new ResolutionDecisionEntity(
                UUID.randomUUID(),
                tender,
                key.targetType(),
                key.targetId(),
                label,
                ResolutionDecisionStatus.RESOLVED,
                ResolutionRule.CORRIGENDUM_SUPERSESSION,
                latestAmendmentValue.getId(),
                bestBaseline != null ? bestBaseline.getId() : previousEffectiveId,
                toJsonIds(allCandidateValues),
                comparison,
                relation,
                explanation,
                formatClarifications(clarifications),
                now
        );
    }

    private ResolutionDecisionEntity resolveBaselineOnly(
            TenderEntity tender,
            LogicalTargetKey key,
            String label,
            List<ExtractedValueEntity> baselineValues,
            List<AmendmentDraft> clarifications,
            UUID previousEffectiveId,
            Map<UUID, PumpRequirementEntity> pumpById,
            Map<UUID, PumpParameterEntity> paramById,
            List<PendingResolutionWarning> warnings,
            Instant now) {
        if (baselineValues.isEmpty()) {
            // Pure requirement-level clarification when no baseline value exists
            return clarifications.isEmpty() ? null : new ResolutionDecisionEntity(
                    UUID.randomUUID(),
                    tender,
                    key.targetType(),
                    key.targetId(),
                    label,
                    ResolutionDecisionStatus.CLARIFIED,
                    ResolutionRule.CLARIFICATION_CONTEXT,
                    null,
                    null,
                    "[]",
                    "CORRIGENDUM/CLARIFICATION (rank 1) adds context",
                    "Clarification note attached without altering numeric specifications",
                    "Clarification context recorded: " + formatClarifications(clarifications),
                    formatClarifications(clarifications),
                    now
            );
        }

        // Ignore NOT_STATED if concrete extracted values exist.
        List<ExtractedValueEntity> concreteValues = baselineValues.stream()
                .filter(v -> v.getExtractionStatus() != ExtractionValueStatus.NOT_STATED)
                .toList();
        if (concreteValues.isEmpty()) {
            concreteValues = baselineValues;
        }

        // Sort concrete values by precedence rank (lowest rank int = highest authority), then uploadedAt ascending.
        List<ExtractedValueEntity> sorted = concreteValues.stream()
                .sorted(Comparator
                        .comparing(ExtractedValueEntity::getPrecedenceRank, rankResolver.precedenceComparator())
                        .thenComparing(PrecedenceResolutionService::sourceUploadedAtOf,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(ExtractedValueEntity::getId))
                .toList();

        Short topRank = sorted.get(0).getPrecedenceRank();
        List<ExtractedValueEntity> topRankValues = sorted.stream()
                .filter(v -> rankResolver.comparePrecedence(v.getPrecedenceRank(), topRank) == 0)
                .toList();

        // Check if values at top rank agree cleanly.
        Map<String, List<ExtractedValueEntity>> topByAgreement = groupByAgreementKey(topRankValues);
        if (topByAgreement.size() > 1) {
            // Equal-precedence conflict (do NOT silently overwrite older requirement!).
            for (ExtractedValueEntity val : baselineValues) {
                val.setResolutionState(ResolutionState.CONFLICTING);
            }
            markTargetConflicting(key, pumpById, paramById);

            List<ExtractedValueEntity> orderedConflictSample = topByAgreement.values().stream()
                    .map(list -> list.get(0))
                    .toList();
            ExtractedValueEntity first = orderedConflictSample.get(0);
            ExtractedValueEntity second = orderedConflictSample.get(1);
            boolean newerWithoutSupersession = isNewerUpload(second, first);

            warnings.add(new PendingResolutionWarning(
                    WarningSeverity.CRITICAL,
                    WarningType.EQUAL_PRECEDENCE_CONFLICT,
                    key.targetType(),
                    key.targetId(),
                    "Equal-precedence conflict for " + label + " (" + rankResolver.describeRank(
                            sourceRoleOf(first), topRank)
                            + "): '" + first.getRawValue() + "' vs '" + second.getRawValue()
                            + "' without explicit supersession.",
                    null,
                    first.getSourceReference(),
                    second.getSourceReference()
            ));

            return new ResolutionDecisionEntity(
                    UUID.randomUUID(),
                    tender,
                    key.targetType(),
                    key.targetId(),
                    label,
                    ResolutionDecisionStatus.CONFLICTING,
                    newerWithoutSupersession
                            ? ResolutionRule.UNSPECIFIED_NEWER_DOC_CONFLICT
                            : ResolutionRule.EQUAL_PRECEDENCE_CONFLICT,
                    null,
                    previousEffectiveId,
                    toJsonIds(baselineValues),
                    buildPrecedenceComparison(baselineValues),
                    "Conflicting documents at equal precedence without explicit supersession",
                    "Multiple equal-precedence documents (" + rankResolver.describeRank(
                            sourceRoleOf(first), topRank)
                            + ") state conflicting values ('" + first.getRawValue() + "' vs '" + second.getRawValue()
                            + "') with no explicit supersession marker. Preserved all evidence as CONFLICTING.",
                    formatClarifications(clarifications),
                    now
            );
        }

        // Unique winning value at top rank!
        ExtractedValueEntity winner = topRankValues.get(0);
        String winnerKey = agreementKey(winner);

        boolean hasDisagreeingLowerRank = false;
        boolean hasCorroboratingValues = concreteValues.size() > 1;
        for (ExtractedValueEntity val : baselineValues) {
            if (val.getId().equals(winner.getId())) {
                val.setResolutionState(ResolutionState.EFFECTIVE);
            } else if (agreementKey(val).equals(winnerKey)) {
                // Agreeing corroboration from another source remains EFFECTIVE
                val.setResolutionState(ResolutionState.EFFECTIVE);
            } else {
                hasDisagreeingLowerRank = true;
                val.setResolutionState(ResolutionState.SUPERSEDED);
            }
        }

        if (!clarifications.isEmpty()) {
            winner.setInterpretationNotes(appendNotes(
                    winner.getInterpretationNotes(),
                    "Clarifications: " + formatClarifications(clarifications)));
        }

        applyEffectiveTargetUpdate(key, winner, pumpById, paramById);

        ResolutionRule rule;
        ResolutionDecisionStatus decisionStatus;
        String explanation;
        if (!clarifications.isEmpty()) {
            rule = ResolutionRule.CLARIFICATION_CONTEXT;
            decisionStatus = ResolutionDecisionStatus.CLARIFIED;
            explanation = "Preserved effective value '" + winner.getRawValue() + "' from "
                    + rankResolver.describeRank(sourceRoleOf(winner), topRank)
                    + " with clarification context attached.";
        } else if (hasDisagreeingLowerRank) {
            rule = ResolutionRule.PRECEDENCE_HIERARCHY;
            decisionStatus = ResolutionDecisionStatus.RESOLVED;
            explanation = rankResolver.describeRank(sourceRoleOf(winner), topRank)
                    + " prevails over lower-ranked conflicting source(s); all conflicting values preserved with SUPERSEDED status.";
        } else if (hasCorroboratingValues) {
            rule = ResolutionRule.CORROBORATED_AGREEMENT;
            decisionStatus = ResolutionDecisionStatus.UNCHANGED;
            explanation = "All " + concreteValues.size() + " supporting document sources corroborate '"
                    + winner.getRawValue() + "'.";
        } else {
            rule = ResolutionRule.SINGLE_SOURCE;
            decisionStatus = ResolutionDecisionStatus.UNCHANGED;
            explanation = "Single source evidence retained from "
                    + sourceFilenameOf(winner)
                    + " (" + rankResolver.describeRank(sourceRoleOf(winner), topRank) + ").";
        }

        return new ResolutionDecisionEntity(
                UUID.randomUUID(),
                tender,
                key.targetType(),
                key.targetId(),
                label,
                decisionStatus,
                rule,
                winner.getId(),
                previousEffectiveId,
                toJsonIds(baselineValues),
                buildPrecedenceComparison(baselineValues),
                hasDisagreeingLowerRank ? "Precedence rank " + topRank + " overrides lower rank(s)" : "No conflict",
                explanation,
                formatClarifications(clarifications),
                now
        );
    }

    /**
     * Guards resolution state lifecycle transitions.
     */
    public void validateTransition(ResolutionState from, ResolutionState to) {
        if (from == ResolutionState.WITHDRAWN && to == ResolutionState.EFFECTIVE) {
            throw new IllegalStateException(
                    "Invalid resolution lifecycle transition from WITHDRAWN to EFFECTIVE without explicit reinstatement.");
        }
    }

    private boolean hasSupersessionCycle(List<ExtractedValueEntity> values) {
        Map<UUID, UUID> supersedesMap = new HashMap<>();
        for (ExtractedValueEntity v : values) {
            if (v.getSupersedesValueId() != null) {
                supersedesMap.put(v.getId(), v.getSupersedesValueId());
            }
        }
        for (UUID startId : supersedesMap.keySet()) {
            Set<UUID> visited = new HashSet<>();
            UUID cursor = startId;
            while (cursor != null) {
                if (!visited.add(cursor)) {
                    return true;
                }
                cursor = supersedesMap.get(cursor);
            }
        }
        return false;
    }

    private boolean hasEqualSequenceCorrigendumConflict(List<AmendmentDraft> modifyingAmendments) {
        if (modifyingAmendments.size() < 2) {
            return false;
        }
        Map<Integer, Set<String>> valuesBySeq = new LinkedHashMap<>();
        for (AmendmentDraft d : modifyingAmendments) {
            int seq = d.entity().getCorrigendum().getSequenceOrder();
            String val = agreementValueForAmendment(d.entity());
            valuesBySeq.computeIfAbsent(seq, k -> new LinkedHashSet<>()).add(val);
        }
        for (Set<String> distinct : valuesBySeq.values()) {
            if (distinct.size() > 1) {
                return true;
            }
        }
        return false;
    }

    private String agreementValueForAmendment(AmendmentItemEntity item) {
        if (item.getAmendmentAction() == AmendmentAction.WITHDRAWS_REQUIREMENT) {
            return "WITHDRAWN";
        }
        String candidate = item.getRevisedNormalizedValue() != null
                ? item.getRevisedNormalizedValue()
                : item.getRevisedRawValue();
        return candidate == null ? "" : candidate.trim().toLowerCase(Locale.ROOT);
    }

    private ExtractedValueEntity findMatchingValueFromDocument(
            List<ExtractedValueEntity> baselineValues,
            UUID documentId,
            String normalizedVal,
            String rawVal) {
        for (ExtractedValueEntity val : baselineValues) {
            TenderDocumentEntity srcDoc = sourceDocOf(val);
            if (srcDoc == null || !srcDoc.getId().equals(documentId)) {
                continue;
            }
            if (normalizedVal != null && val.getNormalizedValue() != null
                    && normalizedVal.trim().equalsIgnoreCase(val.getNormalizedValue().trim())) {
                return val;
            }
            if (rawVal != null && val.getRawValue() != null
                    && rawVal.trim().equalsIgnoreCase(val.getRawValue().trim())) {
                return val;
            }
        }
        return null;
    }

    private ExtractedValueEntity createAmendmentExtractedValue(
            TenderEntity tender,
            LogicalTargetKey key,
            AmendmentItemEntity item) {
        String raw = item.getRevisedRawValue() != null ? item.getRevisedRawValue() : "WITHDRAWN";
        String normalized = item.getRevisedNormalizedValue() != null ? item.getRevisedNormalizedValue() : raw;
        BigDecimal numeric = null;
        String unitOriginal = item.getRevisedUnit();
        String unitNormalized = item.getRevisedUnit();
        ExtractionValueStatus status = ExtractionValueStatus.EXTRACTED;

        if (item.getAmendmentAction() == AmendmentAction.WITHDRAWS_REQUIREMENT) {
            raw = "WITHDRAWN";
            normalized = "WITHDRAWN";
            status = ExtractionValueStatus.NOT_STATED;
        } else if (key.targetType() == ExtractedValueTargetType.PUMP_PARAMETER && item.getTargetParameterName() != null) {
            NormalizedParameterValue norm = unitNormalizationService.normalize(
                    item.getTargetParameterName(), raw, item.getRevisedUnit());
            normalized = norm.normalizedValue();
            numeric = norm.normalizedNumeric();
            unitOriginal = norm.unitOriginal();
            unitNormalized = norm.unitNormalized() != null ? norm.unitNormalized() : norm.unitOriginal();
            status = norm.status();
        } else if (key.targetType() == ExtractedValueTargetType.PUMP_QUANTITY) {
            QuantityInterpretation qty = quantityExtractionService.extract(raw);
            if (qty.totalQuantity() != null) {
                numeric = BigDecimal.valueOf(qty.totalQuantity());
                normalized = String.valueOf(qty.totalQuantity());
                status = qty.status();
            }
            unitOriginal = "nos";
            unitNormalized = "nos";
        }

        ExtractedValueEntity entity = new ExtractedValueEntity(
                UUID.randomUUID(),
                tender,
                item.getSourceReference(),
                key.targetType(),
                key.targetId(),
                raw,
                normalized,
                numeric,
                unitOriginal,
                unitNormalized,
                status,
                (short) 1,
                ResolutionState.ORIGINAL,
                null,
                item.getAssociationConfidence() != null ? item.getAssociationConfidence() : new BigDecimal("0.9200"),
                item.getOriginalTextExcerpt(),
                "Extracted from " + corrigendumRef(item)
        );
        entity.setCorrigendumId(item.getCorrigendum().getId());
        return entity;
    }

    private void applyEffectiveTargetUpdate(
            LogicalTargetKey key,
            ExtractedValueEntity winner,
            Map<UUID, PumpRequirementEntity> pumpById,
            Map<UUID, PumpParameterEntity> paramById) {
        if (key.targetType() == ExtractedValueTargetType.PUMP_PARAMETER) {
            PumpParameterEntity param = paramById.get(key.targetId());
            if (param != null) {
                param.setEffectiveValueId(winner.getId());
                param.setExtractionStatus(winner.getExtractionStatus());
            }
        } else if (key.targetType() == ExtractedValueTargetType.PUMP_QUANTITY) {
            PumpRequirementEntity pump = pumpById.get(key.targetId());
            if (pump != null) {
                if (winner.getExtractionStatus() == ExtractionValueStatus.NOT_STATED) {
                    pump.setQuantityStatus(ExtractionValueStatus.NOT_STATED);
                } else {
                    QuantityInterpretation qty = quantityExtractionService.extract(winner.getRawValue());
                    Integer resolvedQty = qty.totalQuantity();
                    if (resolvedQty == null && winner.getNormalizedNumeric() != null) {
                        resolvedQty = Integer.valueOf(winner.getNormalizedNumeric().intValue());
                    }
                    if (resolvedQty == null) {
                        resolvedQty = pump.getQuantityValue();
                    }
                    pump.setQuantityValue(resolvedQty);
                    pump.setWorkingCount(qty.workingCount());
                    pump.setStandbyCount(qty.standbyCount());
                    pump.setQuantitySourceWording(winner.getRawValue());
                    pump.setQuantityStatus(qty.status() != ExtractionValueStatus.NOT_STATED
                            ? qty.status()
                            : winner.getExtractionStatus());
                }
            }
        }
    }

    private void applyEffectiveTargetWithdrawal(
            LogicalTargetKey key,
            ExtractedValueEntity withdrawalValue,
            Map<UUID, PumpRequirementEntity> pumpById,
            Map<UUID, PumpParameterEntity> paramById) {
        if (key.targetType() == ExtractedValueTargetType.PUMP_PARAMETER) {
            PumpParameterEntity param = paramById.get(key.targetId());
            if (param != null) {
                param.setEffectiveValueId(withdrawalValue.getId());
                param.setExtractionStatus(ExtractionValueStatus.NOT_STATED);
            }
        } else if (key.targetType() == ExtractedValueTargetType.PUMP_QUANTITY) {
            PumpRequirementEntity pump = pumpById.get(key.targetId());
            if (pump != null) {
                pump.setQuantityValue(0);
                pump.setWorkingCount(null);
                pump.setStandbyCount(null);
                pump.setQuantitySourceWording("WITHDRAWN");
                pump.setQuantityStatus(ExtractionValueStatus.NOT_STATED);
            }
        }
    }

    private void markTargetConflicting(
            LogicalTargetKey key,
            Map<UUID, PumpRequirementEntity> pumpById,
            Map<UUID, PumpParameterEntity> paramById) {
        if (key.targetType() == ExtractedValueTargetType.PUMP_PARAMETER) {
            PumpParameterEntity param = paramById.get(key.targetId());
            if (param != null) {
                param.setEffectiveValueId(null);
                param.setExtractionStatus(ExtractionValueStatus.CONFLICTING);
            }
        } else if (key.targetType() == ExtractedValueTargetType.PUMP_QUANTITY) {
            PumpRequirementEntity pump = pumpById.get(key.targetId());
            if (pump != null) {
                pump.setQuantityStatus(ExtractionValueStatus.CONFLICTING);
            }
        }
    }

    private ExtractedValueEntity selectBestBaselineCandidate(List<ExtractedValueEntity> baselineValues) {
        if (baselineValues.isEmpty()) {
            return null;
        }
        return baselineValues.stream()
                .sorted(Comparator
                        .comparing(ExtractedValueEntity::getPrecedenceRank, rankResolver.precedenceComparator())
                        .thenComparing(ExtractedValueEntity::getId))
                .findFirst()
                .orElse(null);
    }

    private UUID findPreviousEffectiveId(List<ExtractedValueEntity> baselineValues) {
        return baselineValues.stream()
                .filter(v -> v.getResolutionState() == ResolutionState.EFFECTIVE)
                .map(ExtractedValueEntity::getId)
                .findFirst()
                .orElse(null);
    }

    private Map<String, List<ExtractedValueEntity>> groupByAgreementKey(List<ExtractedValueEntity> values) {
        Map<String, List<ExtractedValueEntity>> grouped = new LinkedHashMap<>();
        for (ExtractedValueEntity val : values) {
            grouped.computeIfAbsent(agreementKey(val), k -> new ArrayList<>()).add(val);
        }
        return grouped;
    }

    private String agreementKey(ExtractedValueEntity val) {
        if (val.getNormalizedNumeric() != null) {
            String num = val.getNormalizedNumeric().stripTrailingZeros().toPlainString();
            String unit = val.getUnitNormalized() == null ? "" : val.getUnitNormalized().trim().toLowerCase(Locale.ROOT);
            return num + "|" + unit;
        }
        String norm = val.getNormalizedValue() != null ? val.getNormalizedValue() : val.getRawValue();
        return norm == null ? "" : norm.trim().toLowerCase(Locale.ROOT);
    }

    private boolean isNewerUpload(ExtractedValueEntity candidate, ExtractedValueEntity baseline) {
        Instant a = sourceUploadedAtOf(candidate);
        Instant b = sourceUploadedAtOf(baseline);
        return a != null && b != null && a.isAfter(b);
    }

    private String buildRequirementLabel(
            LogicalTargetKey key,
            Map<UUID, PumpRequirementEntity> pumpById,
            Map<UUID, PumpParameterEntity> paramById) {
        if (key.targetType() == ExtractedValueTargetType.PUMP_PARAMETER) {
            PumpParameterEntity param = paramById.get(key.targetId());
            if (param != null) {
                return param.getPumpRequirement().getPumpName() + " :: " + param.getDisplayLabel();
            }
        } else {
            PumpRequirementEntity pump = pumpById.get(key.targetId());
            if (pump != null) {
                return pump.getPumpName() + " :: "
                        + (key.targetType() == ExtractedValueTargetType.PUMP_QUANTITY ? "Quantity" : "Requirement");
            }
        }
        return key.targetType().name() + " :: " + key.targetId();
    }

    private String buildPrecedenceComparison(List<ExtractedValueEntity> values) {
        List<String> parts = new ArrayList<>();
        for (ExtractedValueEntity v : values) {
            String docName = sourceFilenameOf(v);
            String rankDesc = rankResolver.describeRank(
                    sourceRoleOf(v), v.getPrecedenceRank());
            parts.add(docName + " [" + rankDesc + "] = " + v.getRawValue());
        }
        return String.join(" | ", parts);
    }

    private static TenderDocumentEntity sourceDocOf(ExtractedValueEntity val) {
        return val != null && val.getSourceReference() != null ? val.getSourceReference().getDocument() : null;
    }

    private static DocumentRole sourceRoleOf(ExtractedValueEntity val) {
        TenderDocumentEntity doc = sourceDocOf(val);
        return doc != null ? doc.getDocumentRole() : DocumentRole.UNKNOWN;
    }

    private static String sourceFilenameOf(ExtractedValueEntity val) {
        TenderDocumentEntity doc = sourceDocOf(val);
        return doc != null ? doc.getOriginalFilename() : "Unlinked Source";
    }

    private static Instant sourceUploadedAtOf(ExtractedValueEntity val) {
        TenderDocumentEntity doc = sourceDocOf(val);
        return doc != null ? doc.getUploadedAt() : null;
    }

    private String formatClarifications(List<AmendmentDraft> clarifications) {
        if (clarifications.isEmpty()) {
            return null;
        }
        return clarifications.stream()
                .map(d -> corrigendumRef(d.entity()) + ": "
                        + (d.entity().getClarificationNotes() != null
                        ? d.entity().getClarificationNotes()
                        : d.entity().getOriginalTextExcerpt()))
                .reduce((a, b) -> a + "; " + b)
                .orElse(null);
    }

    private ResolutionDecisionEntity buildMetadataDecision(TenderEntity tender, AmendmentItemEntity item, Instant now) {
        return new ResolutionDecisionEntity(
                UUID.randomUUID(),
                tender,
                ExtractedValueTargetType.TENDER_METADATA,
                tender.getId(),
                "Tender Metadata :: Bid Submission Deadline",
                ResolutionDecisionStatus.RESOLVED,
                ResolutionRule.CORRIGENDUM_SUPERSESSION,
                null,
                null,
                "[]",
                corrigendumRef(item) + " (rank 1) supersedes prior tender submission schedule",
                "Deadline extended to " + safeLabel(item.getRevisedRawValue()),
                "Deadline extension captured from " + corrigendumRef(item) + ": " + safeLabel(item.getOriginalTextExcerpt()),
                null,
                now
        );
    }

    private String corrigendumRef(AmendmentItemEntity item) {
        String num = item.getCorrigendum().getCorrigendumNumber();
        return num != null
                ? item.getCorrigendum().getCorrigendumType().name() + " #" + num
                : item.getCorrigendum().getTitle();
    }

    private String toJsonIds(List<ExtractedValueEntity> values) {
        List<UUID> ids = values.stream()
                .map(ExtractedValueEntity::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        try {
            return objectMapper.writeValueAsString(ids);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private String appendNotes(String existing, String addition) {
        if (addition == null || addition.isBlank()) {
            return existing;
        }
        if (existing == null || existing.isBlank()) {
            return addition;
        }
        return existing.contains(addition) ? existing : existing + " | " + addition;
    }

    private String paramKey(UUID pumpId, String canonicalName) {
        return pumpId + "::" + (canonicalName == null ? "" : canonicalName.toLowerCase(Locale.ROOT));
    }

    private String safeLabel(String value) {
        return value == null ? "" : value;
    }

    private record LogicalTargetKey(ExtractedValueTargetType targetType, UUID targetId) {
    }

    public record ResolutionOutcome(
            List<PumpParameterEntity> newlyCreatedParameters,
            List<ExtractedValueEntity> newlyCreatedValues,
            List<ResolutionDecisionEntity> decisions,
            List<PendingResolutionWarning> warnings) {
    }
}

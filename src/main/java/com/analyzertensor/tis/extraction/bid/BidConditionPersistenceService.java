package com.analyzertensor.tis.extraction.bid;

import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.extraction.bid.BidConditionValidationService.ResolvedBidCondition;
import com.analyzertensor.tis.extraction.bid.BidConditionValidationService.ResolvedConditionValue;
import com.analyzertensor.tis.extraction.bid.BidConditionValidationService.ResolvedDocumentRequirement;
import com.analyzertensor.tis.extraction.bid.BidConditionValidationService.ValidatedBidExtraction;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.BidConditionCandidate;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.DocumentRequirementCandidate;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.ExtractedConditionValueDraft;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.PendingBidWarning;
import com.analyzertensor.tis.persistence.entity.BidConditionEntity;
import com.analyzertensor.tis.persistence.entity.BidDocumentRequirementEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.persistence.entity.ValidationWarningEntity;
import com.analyzertensor.tis.persistence.repository.BidConditionRepository;
import com.analyzertensor.tis.persistence.repository.BidDocumentRequirementRepository;
import com.analyzertensor.tis.persistence.repository.ExtractedValueRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.persistence.repository.ValidationWarningRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotently persists bid condition hierarchies, document requirements,
 * historical condition value ledgers, and validation warnings per tender.
 */
@Service
public class BidConditionPersistenceService {

    private static final Set<ExtractedValueTargetType> BID_TARGET_TYPES = Set.of(
            ExtractedValueTargetType.BID_CONDITION
    );

    private final TenderRepository tenderRepository;
    private final BidConditionRepository bidConditionRepository;
    private final BidDocumentRequirementRepository bidDocumentRequirementRepository;
    private final ExtractedValueRepository extractedValueRepository;
    private final ValidationWarningRepository validationWarningRepository;

    public BidConditionPersistenceService(
            TenderRepository tenderRepository,
            BidConditionRepository bidConditionRepository,
            BidDocumentRequirementRepository bidDocumentRequirementRepository,
            ExtractedValueRepository extractedValueRepository,
            ValidationWarningRepository validationWarningRepository) {
        this.tenderRepository = tenderRepository;
        this.bidConditionRepository = bidConditionRepository;
        this.bidDocumentRequirementRepository = bidDocumentRequirementRepository;
        this.extractedValueRepository = extractedValueRepository;
        this.validationWarningRepository = validationWarningRepository;
    }

    @Transactional
    public void replaceBidExtractionResults(UUID tenderId, ValidatedBidExtraction validated) {
        TenderEntity tender = tenderRepository.findById(tenderId)
                .orElseThrow(() -> new TenderNotFoundException(tenderId));

        // 1. Clean prior Phase 6 bid-condition records safely without affecting Phase 2-5 artifacts.
        validationWarningRepository.deleteByTenderIdAndTargetTypeIn(tenderId, BID_TARGET_TYPES);
        bidDocumentRequirementRepository.deleteByTenderId(tenderId);
        bidDocumentRequirementRepository.flush();

        List<BidConditionEntity> existingConditions =
                bidConditionRepository.findByTenderIdWithSourceOrderByConditionCodeAsc(tenderId);
        if (!existingConditions.isEmpty()) {
            for (BidConditionEntity c : existingConditions) {
                c.setEffectiveValueId(null);
            }
            bidConditionRepository.flush();
            List<BidConditionEntity> children = existingConditions.stream()
                    .filter(c -> c.getParentCondition() != null)
                    .toList();
            List<BidConditionEntity> roots = existingConditions.stream()
                    .filter(c -> c.getParentCondition() == null)
                    .toList();
            if (!children.isEmpty()) {
                bidConditionRepository.deleteAllInBatch(children);
                bidConditionRepository.flush();
            }
            if (!roots.isEmpty()) {
                bidConditionRepository.deleteAllInBatch(roots);
                bidConditionRepository.flush();
            }
        }

        extractedValueRepository.deleteByTenderIdAndTargetTypeIn(tenderId, BID_TARGET_TYPES);
        extractedValueRepository.flush();

        // 2. Materialize condition tree + extracted value ledgers
        List<BidConditionEntity> savedConditions = new ArrayList<>();
        List<ExtractedValueEntity> allValues = new ArrayList<>();
        Map<BidConditionEntity, UUID> pendingEffectiveLinks = new LinkedHashMap<>();

        for (ResolvedBidCondition resolved : validated.conditions()) {
            BidConditionEntity rootEntity = toConditionEntity(tender, null, resolved.conditionCode(), resolved.candidate());
            savedConditions.add(rootEntity);
            materializeValues(tender, rootEntity, resolved.valueHistory(), allValues, pendingEffectiveLinks);

            for (ResolvedBidCondition childResolved : resolved.children()) {
                BidConditionEntity childEntity = toConditionEntity(
                        tender, rootEntity, childResolved.conditionCode(), childResolved.candidate());
                savedConditions.add(childEntity);
                materializeValues(tender, childEntity, childResolved.valueHistory(), allValues, pendingEffectiveLinks);
            }
        }

        if (!savedConditions.isEmpty()) {
            bidConditionRepository.saveAll(savedConditions);
            bidConditionRepository.flush();
        }
        if (!allValues.isEmpty()) {
            List<ExtractedValueEntity> baseValues = allValues.stream()
                    .filter(v -> v.getSupersedesValueId() == null)
                    .toList();
            List<ExtractedValueEntity> supersedingValues = allValues.stream()
                    .filter(v -> v.getSupersedesValueId() != null)
                    .toList();
            if (!baseValues.isEmpty()) {
                extractedValueRepository.saveAll(baseValues);
                extractedValueRepository.flush();
            }
            if (!supersedingValues.isEmpty()) {
                extractedValueRepository.saveAll(supersedingValues);
                extractedValueRepository.flush();
            }
        }
        if (!pendingEffectiveLinks.isEmpty()) {
            for (Map.Entry<BidConditionEntity, UUID> link : pendingEffectiveLinks.entrySet()) {
                link.getKey().setEffectiveValueId(link.getValue());
            }
            bidConditionRepository.saveAll(pendingEffectiveLinks.keySet());
        }

        // 3. Persist required/conditional/optional submission document checklist
        if (!validated.documentRequirements().isEmpty()) {
            List<BidDocumentRequirementEntity> docReqEntities = new ArrayList<>();
            for (ResolvedDocumentRequirement req : validated.documentRequirements()) {
                DocumentRequirementCandidate c = req.candidate();
                BidConditionEntity linkedCond = savedConditions.stream()
                        .filter(bc -> bc.getPrimarySourceReference() != null
                                && c.primarySourceReference() != null
                                && bc.getPrimarySourceReference().getId().equals(c.primarySourceReference().getId()))
                        .findFirst()
                        .orElse(null);

                docReqEntities.add(new BidDocumentRequirementEntity(
                        UUID.randomUUID(),
                        tender,
                        linkedCond,
                        req.requirementCode(),
                        c.documentName(),
                        c.purpose(),
                        c.requirementLevel(),
                        c.applicableBidderCategory(),
                        c.relatedCriterion(),
                        c.issuingAuthority(),
                        c.submissionStage(),
                        c.clauseNumber(),
                        c.originalWording(),
                        c.extractionStatus(),
                        c.confidence(),
                        c.interpretationNotes(),
                        c.primarySourceReference()
                ));
            }
            bidDocumentRequirementRepository.saveAll(docReqEntities);
        }

        // 4. Persist Phase 6 validation warnings tagged as BID_CONDITION
        if (!validated.warnings().isEmpty()) {
            List<ValidationWarningEntity> warningEntities = validated.warnings().stream()
                    .map(w -> toWarningEntity(tender, w))
                    .toList();
            validationWarningRepository.saveAll(warningEntities);
        }
    }

    private BidConditionEntity toConditionEntity(
            TenderEntity tender,
            BidConditionEntity parent,
            String code,
            BidConditionCandidate c) {
        return new BidConditionEntity(
                UUID.randomUUID(),
                tender,
                parent,
                code,
                c.category(),
                c.subType(),
                c.title(),
                c.originalText(),
                c.structuredSummary(),
                c.requirementLevel(),
                c.applicability(),
                c.logicalOperator(),
                c.groupOrder(),
                c.thresholdOperator(),
                c.thresholdWording(),
                c.amountNumeric(),
                c.currencyCode(),
                c.normalizedAmount(),
                c.percentageValue(),
                c.durationValue(),
                c.durationUnit(),
                c.requiredCount(),
                c.financialYearRange(),
                c.eventDateType(),
                c.eventTimestampText(),
                c.locationText(),
                c.paymentMethods(),
                c.exceptionsExemptions(),
                c.clauseNumber(),
                c.extractionStatus(),
                c.confidence(),
                c.evidenceText(),
                c.interpretationNotes(),
                null,
                c.primarySourceReference()
        );
    }

    private void materializeValues(
            TenderEntity tender,
            BidConditionEntity condition,
            List<ResolvedConditionValue> history,
            List<ExtractedValueEntity> allValues,
            Map<BidConditionEntity, UUID> pendingEffectiveLinks) {
        if (history == null || history.isEmpty()) {
            return;
        }
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < history.size(); i++) {
            ids.add(UUID.randomUUID());
        }
        // Build non-superseding records first so self-referential fk_extracted_values_supersedes inserts in valid order.
        List<ExtractedValueEntity> batch = new ArrayList<>();
        for (int i = 0; i < history.size(); i++) {
            ResolvedConditionValue item = history.get(i);
            ExtractedConditionValueDraft vd = item.draft();
            UUID valId = ids.get(i);
            UUID supersedesId = (item.supersedesHistoryIndex() != null
                    && item.supersedesHistoryIndex() >= 0
                    && item.supersedesHistoryIndex() < ids.size())
                    ? ids.get(item.supersedesHistoryIndex())
                    : null;

            ExtractedValueEntity ev = new ExtractedValueEntity(
                    valId,
                    tender,
                    vd.sourceReference(),
                    ExtractedValueTargetType.BID_CONDITION,
                    condition.getId(),
                    vd.rawValue(),
                    vd.normalizedValue(),
                    vd.normalizedNumeric(),
                    vd.unitOriginal(),
                    vd.unitNormalized(),
                    vd.extractionStatus(),
                    vd.precedenceRank(),
                    item.resolutionState(),
                    supersedesId,
                    vd.confidence(),
                    vd.evidenceText(),
                    vd.interpretationNotes()
            );
            ev.setCorrigendumId(vd.corrigendumId());
            batch.add(ev);

            if (item.primaryEffective() && item.resolutionState() == ResolutionState.EFFECTIVE) {
                pendingEffectiveLinks.put(condition, valId);
            }
        }
        // Add targets (supersedesValueId == null) before records that reference them.
        batch.stream().filter(ev -> ev.getSupersedesValueId() == null).forEach(allValues::add);
        batch.stream().filter(ev -> ev.getSupersedesValueId() != null).forEach(allValues::add);
    }

    private ValidationWarningEntity toWarningEntity(TenderEntity tender, PendingBidWarning w) {
        return new ValidationWarningEntity(
                UUID.randomUUID(),
                tender,
                w.severity(),
                w.warningType(),
                ExtractedValueTargetType.BID_CONDITION,
                w.targetId(),
                w.message(),
                w.detailsJson(),
                w.primarySourceReference(),
                w.secondarySourceReference()
        );
    }
}

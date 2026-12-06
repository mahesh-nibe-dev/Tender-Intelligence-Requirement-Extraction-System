package com.analyzertensor.tis.extraction.bid;

import com.analyzertensor.tis.common.enums.AmendmentAction;
import com.analyzertensor.tis.common.enums.AmendmentAssociationStatus;
import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.extraction.bid.BidConditionValidationService.ValidatedBidExtraction;
import com.analyzertensor.tis.extraction.bid.BidEligibilityExtractionService.ExtractionDraftBatch;
import com.analyzertensor.tis.persistence.entity.AmendmentItemEntity;
import com.analyzertensor.tis.persistence.entity.BidConditionEntity;
import com.analyzertensor.tis.persistence.entity.BidDocumentRequirementEntity;
import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.ValidationWarningEntity;
import com.analyzertensor.tis.persistence.repository.AmendmentItemRepository;
import com.analyzertensor.tis.persistence.repository.BidConditionRepository;
import com.analyzertensor.tis.persistence.repository.BidDocumentRequirementRepository;
import com.analyzertensor.tis.persistence.repository.CorrigendumRepository;
import com.analyzertensor.tis.persistence.repository.ExtractedContentRepository;
import com.analyzertensor.tis.persistence.repository.ExtractedValueRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.persistence.repository.ValidationWarningRepository;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Coordinates per-tender concurrency-safe extraction, Phase 5 corrigendum integration,
 * validation, persistence, and filtered retrieval for bid eligibility and tender conditions.
 */
@Service
public class BidConditionExtractionOrchestrator {

    private static final Set<ExtractedValueTargetType> BID_TARGET_TYPES = EnumSet.of(
            ExtractedValueTargetType.BID_CONDITION
    );

    private final TenderRepository tenderRepository;
    private final ExtractedContentRepository extractedContentRepository;
    private final CorrigendumRepository corrigendumRepository;
    private final AmendmentItemRepository amendmentItemRepository;
    private final BidConditionRepository bidConditionRepository;
    private final BidDocumentRequirementRepository bidDocumentRequirementRepository;
    private final ExtractedValueRepository extractedValueRepository;
    private final ValidationWarningRepository validationWarningRepository;
    private final BidEligibilityExtractionService extractionService;
    private final BidConditionValidationService validationService;
    private final BidConditionPersistenceService persistenceService;

    private final Map<UUID, ReentrantLock> tenderLocks = new ConcurrentHashMap<>();

    public BidConditionExtractionOrchestrator(
            TenderRepository tenderRepository,
            ExtractedContentRepository extractedContentRepository,
            CorrigendumRepository corrigendumRepository,
            AmendmentItemRepository amendmentItemRepository,
            BidConditionRepository bidConditionRepository,
            BidDocumentRequirementRepository bidDocumentRequirementRepository,
            ExtractedValueRepository extractedValueRepository,
            ValidationWarningRepository validationWarningRepository,
            BidEligibilityExtractionService extractionService,
            BidConditionValidationService validationService,
            BidConditionPersistenceService persistenceService) {
        this.tenderRepository = tenderRepository;
        this.extractedContentRepository = extractedContentRepository;
        this.corrigendumRepository = corrigendumRepository;
        this.amendmentItemRepository = amendmentItemRepository;
        this.bidConditionRepository = bidConditionRepository;
        this.bidDocumentRequirementRepository = bidDocumentRequirementRepository;
        this.extractedValueRepository = extractedValueRepository;
        this.validationWarningRepository = validationWarningRepository;
        this.extractionService = extractionService;
        this.validationService = validationService;
        this.persistenceService = persistenceService;
    }

    public BidExtractionSnapshot extractBidConditions(UUID tenderId) {
        if (!tenderRepository.existsById(tenderId)) {
            throw new TenderNotFoundException(tenderId);
        }
        ReentrantLock lock = tenderLocks.computeIfAbsent(tenderId, ignored -> new ReentrantLock());
        lock.lock();
        try {
            List<ExtractedContentEntity> segments =
                    extractedContentRepository.findByTenderIdWithDocumentAndSourceOrderByDocumentAndSequenceAsc(tenderId);

            boolean hasUsableContent = segments.stream().anyMatch(s ->
                    s.getProcessingStatus() == SegmentProcessingStatus.EXTRACTED
                            && s.getContentKind() != ContentKind.EMPTY_PAGE
                            && s.getContentKind() != ContentKind.EMPTY_WORKSHEET
                            && s.getRawText() != null
                            && !s.getRawText().isBlank());

            Map<UUID, CorrigendumEntity> corrigendaByDocId = corrigendumRepository
                    .findByTenderIdWithDocumentOrderBySequenceOrderAsc(tenderId)
                    .stream()
                    .collect(Collectors.toMap(c -> c.getDocument().getId(), c -> c, (a, b) -> a));

            List<AmendmentItemEntity> deadlineAmendments = amendmentItemRepository
                    .findByTenderIdWithCorrigendumAndSource(tenderId)
                    .stream()
                    .filter(a -> a.getAmendmentAction() == AmendmentAction.EXTENDS_DEADLINE
                            && a.getAssociationStatus() == AmendmentAssociationStatus.MATCHED)
                    .toList();

            ExtractionDraftBatch draft = extractionService.extractFromSegments(segments, corrigendaByDocId);
            ValidatedBidExtraction validated = validationService.validateAndResolve(
                    draft, deadlineAmendments, hasUsableContent);

            persistenceService.replaceBidExtractionResults(tenderId, validated);
            return getBidConditions(tenderId, null, null);
        } finally {
            lock.unlock();
        }
    }

    @Transactional(readOnly = true)
    public BidExtractionSnapshot getBidConditions(
            UUID tenderId,
            BidConditionCategory categoryFilter,
            BidConditionStatus statusFilter) {
        if (!tenderRepository.existsById(tenderId)) {
            throw new TenderNotFoundException(tenderId);
        }

        List<BidConditionEntity> allConditions =
                bidConditionRepository.findByTenderIdWithSourceOrderByConditionCodeAsc(tenderId);
        List<BidConditionEntity> filteredConditions = (categoryFilter == null && statusFilter == null)
                ? allConditions
                : bidConditionRepository.findByTenderIdFiltered(tenderId, categoryFilter, statusFilter);

        List<BidDocumentRequirementEntity> docReqs =
                bidDocumentRequirementRepository.findByTenderIdWithSourceOrderByCodeAsc(tenderId);

        List<ExtractedValueEntity> values =
                extractedValueRepository.findByTenderIdAndTargetTypeInWithSource(tenderId, BID_TARGET_TYPES);
        Map<UUID, List<ExtractedValueEntity>> valuesByTargetId = values.stream()
                .collect(Collectors.groupingBy(ExtractedValueEntity::getTargetId));

        List<ValidationWarningEntity> warnings =
                validationWarningRepository.findByTenderIdAndTargetTypesWithSource(tenderId, BID_TARGET_TYPES);

        return new BidExtractionSnapshot(
                tenderId,
                allConditions,
                filteredConditions,
                docReqs,
                valuesByTargetId,
                warnings
        );
    }

    public record BidExtractionSnapshot(
            UUID tenderId,
            List<BidConditionEntity> allConditions,
            List<BidConditionEntity> filteredConditions,
            List<BidDocumentRequirementEntity> documentRequirements,
            Map<UUID, List<ExtractedValueEntity>> valuesByTargetId,
            List<ValidationWarningEntity> warnings) {
    }
}

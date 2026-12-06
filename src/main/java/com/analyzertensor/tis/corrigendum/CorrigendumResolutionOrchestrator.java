package com.analyzertensor.tis.corrigendum;

import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ResolutionDecisionStatus;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.persistence.entity.AmendmentItemEntity;
import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.entity.ResolutionDecisionEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.ValidationWarningEntity;
import com.analyzertensor.tis.persistence.repository.AmendmentItemRepository;
import com.analyzertensor.tis.persistence.repository.CorrigendumRepository;
import com.analyzertensor.tis.persistence.repository.ExtractedValueRepository;
import com.analyzertensor.tis.persistence.repository.PumpParameterRepository;
import com.analyzertensor.tis.persistence.repository.PumpRequirementRepository;
import com.analyzertensor.tis.persistence.repository.ResolutionDecisionRepository;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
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
 * Coordinates per-tender concurrency-safe corrigendum resolution execution and
 * read-only snapshot retrieval for resolution status, audit trails, and conflicts.
 */
@Service
public class CorrigendumResolutionOrchestrator {

    private static final Set<ExtractedValueTargetType> ALL_RESOLUTION_TARGETS = EnumSet.of(
            ExtractedValueTargetType.PUMP_REQUIREMENT,
            ExtractedValueTargetType.PUMP_PARAMETER,
            ExtractedValueTargetType.PUMP_QUANTITY,
            ExtractedValueTargetType.TENDER_METADATA
    );

    private static final Set<ResolutionDecisionStatus> CONFLICT_REVIEW_STATUSES = EnumSet.of(
            ResolutionDecisionStatus.CONFLICTING,
            ResolutionDecisionStatus.AMBIGUOUS,
            ResolutionDecisionStatus.WITHDRAWN
    );

    private final TenderRepository tenderRepository;
    private final TenderDocumentRepository tenderDocumentRepository;
    private final CorrigendumResolutionPersistenceService persistenceService;
    private final CorrigendumRepository corrigendumRepository;
    private final AmendmentItemRepository amendmentItemRepository;
    private final ResolutionDecisionRepository resolutionDecisionRepository;
    private final PumpRequirementRepository pumpRequirementRepository;
    private final PumpParameterRepository pumpParameterRepository;
    private final ExtractedValueRepository extractedValueRepository;
    private final ValidationWarningRepository validationWarningRepository;

    private final Map<UUID, ReentrantLock> tenderLocks = new ConcurrentHashMap<>();

    public CorrigendumResolutionOrchestrator(
            TenderRepository tenderRepository,
            TenderDocumentRepository tenderDocumentRepository,
            CorrigendumResolutionPersistenceService persistenceService,
            CorrigendumRepository corrigendumRepository,
            AmendmentItemRepository amendmentItemRepository,
            ResolutionDecisionRepository resolutionDecisionRepository,
            PumpRequirementRepository pumpRequirementRepository,
            PumpParameterRepository pumpParameterRepository,
            ExtractedValueRepository extractedValueRepository,
            ValidationWarningRepository validationWarningRepository) {
        this.tenderRepository = tenderRepository;
        this.tenderDocumentRepository = tenderDocumentRepository;
        this.persistenceService = persistenceService;
        this.corrigendumRepository = corrigendumRepository;
        this.amendmentItemRepository = amendmentItemRepository;
        this.resolutionDecisionRepository = resolutionDecisionRepository;
        this.pumpRequirementRepository = pumpRequirementRepository;
        this.pumpParameterRepository = pumpParameterRepository;
        this.extractedValueRepository = extractedValueRepository;
        this.validationWarningRepository = validationWarningRepository;
    }

    /**
     * Executes idempotent corrigendum and precedence resolution serialized per tender
     * so concurrent requests wait cleanly and commit without duplicate rows.
     */
    public ResolutionSnapshot resolveTender(UUID tenderId) {
        if (!tenderRepository.existsById(tenderId)) {
            throw new TenderNotFoundException(tenderId);
        }
        ReentrantLock lock = tenderLocks.computeIfAbsent(tenderId, ignored -> new ReentrantLock());
        lock.lock();
        try {
            persistenceService.resolveAndPersist(tenderId);
            return getResolutionSnapshot(tenderId);
        } finally {
            lock.unlock();
        }
    }

    @Transactional(readOnly = true)
    public ResolutionSnapshot getResolutionSnapshot(UUID tenderId) {
        if (!tenderRepository.existsById(tenderId)) {
            throw new TenderNotFoundException(tenderId);
        }
        List<TenderDocumentEntity> documents = tenderDocumentRepository.findByTenderIdOrderByUploadedAtAsc(tenderId);
        List<CorrigendumEntity> corrigenda =
                corrigendumRepository.findByTenderIdWithDocumentOrderBySequenceOrderAsc(tenderId);
        List<AmendmentItemEntity> amendments =
                amendmentItemRepository.findByTenderIdWithCorrigendumAndSource(tenderId);
        List<ResolutionDecisionEntity> decisions =
                resolutionDecisionRepository.findByTenderIdOrderByLogicalRequirementLabelAsc(tenderId);
        List<PumpRequirementEntity> pumps =
                pumpRequirementRepository.findByTenderIdWithSourceOrderByPumpCodeAsc(tenderId);
        List<UUID> pumpIds = pumps.stream().map(PumpRequirementEntity::getId).toList();
        List<PumpParameterEntity> parameters = pumpIds.isEmpty()
                ? List.of()
                : pumpParameterRepository.findByPumpRequirementIdInOrderByParameterGroupAscParameterNameAsc(pumpIds);
        List<ExtractedValueEntity> values =
                extractedValueRepository.findByTenderIdAndTargetTypeInWithSource(tenderId, ALL_RESOLUTION_TARGETS);
        List<ValidationWarningEntity> warnings =
                validationWarningRepository.findByTenderIdAndTargetTypesWithSource(tenderId, ALL_RESOLUTION_TARGETS);

        return new ResolutionSnapshot(
                tenderId,
                documents,
                corrigenda,
                amendments,
                decisions,
                pumps,
                parameters,
                values,
                warnings
        );
    }

    @Transactional(readOnly = true)
    public ConflictReviewSnapshot getConflictsForReview(UUID tenderId) {
        ResolutionSnapshot snapshot = getResolutionSnapshot(tenderId);
        List<ResolutionDecisionEntity> reviewDecisions = snapshot.decisions().stream()
                .filter(d -> CONFLICT_REVIEW_STATUSES.contains(d.getResolutionStatus()))
                .toList();
        List<AmendmentItemEntity> unresolvedAmendments = snapshot.amendments().stream()
                .filter(a -> a.getAssociationStatus().name().equals("AMBIGUOUS")
                        || a.getAssociationStatus().name().equals("UNMATCHED")
                        || a.getAssociationStatus().name().equals("CONFLICTING"))
                .toList();
        return new ConflictReviewSnapshot(
                tenderId,
                reviewDecisions,
                unresolvedAmendments,
                snapshot.warnings(),
                snapshot.values().stream()
                        .collect(Collectors.groupingBy(ExtractedValueEntity::getId))
        );
    }

    public record ResolutionSnapshot(
            UUID tenderId,
            List<TenderDocumentEntity> documents,
            List<CorrigendumEntity> corrigenda,
            List<AmendmentItemEntity> amendments,
            List<ResolutionDecisionEntity> decisions,
            List<PumpRequirementEntity> pumps,
            List<PumpParameterEntity> parameters,
            List<ExtractedValueEntity> values,
            List<ValidationWarningEntity> warnings) {
    }

    public record ConflictReviewSnapshot(
            UUID tenderId,
            List<ResolutionDecisionEntity> flaggedDecisions,
            List<AmendmentItemEntity> unresolvedAmendments,
            List<ValidationWarningEntity> warnings,
            Map<UUID, List<ExtractedValueEntity>> valuesById) {
    }
}

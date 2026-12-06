package com.analyzertensor.tis.extraction.pump;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.extraction.pump.PumpParameterExtractionService.ExtractionRunOutput;
import com.analyzertensor.tis.extraction.pump.PumpValidationService.ValidatedPumpExtraction;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.entity.ValidationWarningEntity;
import com.analyzertensor.tis.persistence.repository.ExtractedContentRepository;
import com.analyzertensor.tis.persistence.repository.ExtractedValueRepository;
import com.analyzertensor.tis.persistence.repository.PumpParameterRepository;
import com.analyzertensor.tis.persistence.repository.PumpRequirementRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.persistence.repository.ValidationWarningRepository;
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
 * Coordinates pump requirement extraction from processed tender content and retrieves
 * persisted pump intelligence with full parameter/value history and source traceability.
 */
@Service
public class PumpExtractionOrchestrator {

    private static final Set<ExtractedValueTargetType> PUMP_TARGET_TYPES = Set.of(
            ExtractedValueTargetType.PUMP_REQUIREMENT,
            ExtractedValueTargetType.PUMP_PARAMETER,
            ExtractedValueTargetType.PUMP_QUANTITY
    );

    private final TenderRepository tenderRepository;
    private final ExtractedContentRepository extractedContentRepository;
    private final PumpParameterExtractionService extractionService;
    private final PumpValidationService validationService;
    private final PumpExtractionPersistenceService persistenceService;
    private final PumpRequirementRepository pumpRequirementRepository;
    private final PumpParameterRepository pumpParameterRepository;
    private final ExtractedValueRepository extractedValueRepository;
    private final ValidationWarningRepository validationWarningRepository;

    private final Map<UUID, ReentrantLock> tenderLocks = new ConcurrentHashMap<>();

    public PumpExtractionOrchestrator(
            TenderRepository tenderRepository,
            ExtractedContentRepository extractedContentRepository,
            PumpParameterExtractionService extractionService,
            PumpValidationService validationService,
            PumpExtractionPersistenceService persistenceService,
            PumpRequirementRepository pumpRequirementRepository,
            PumpParameterRepository pumpParameterRepository,
            ExtractedValueRepository extractedValueRepository,
            ValidationWarningRepository validationWarningRepository) {
        this.tenderRepository = tenderRepository;
        this.extractedContentRepository = extractedContentRepository;
        this.extractionService = extractionService;
        this.validationService = validationService;
        this.persistenceService = persistenceService;
        this.pumpRequirementRepository = pumpRequirementRepository;
        this.pumpParameterRepository = pumpParameterRepository;
        this.extractedValueRepository = extractedValueRepository;
        this.validationWarningRepository = validationWarningRepository;
    }

    public PumpExtractionSnapshot extractPumps(UUID tenderId) {
        if (!tenderRepository.existsById(tenderId)) {
            throw new TenderNotFoundException(tenderId);
        }

        ReentrantLock lock = tenderLocks.computeIfAbsent(tenderId, k -> new ReentrantLock());
        lock.lock();
        try {
            List<ExtractedContentEntity> contents = extractedContentRepository
                    .findByTenderIdWithDocumentAndSourceOrderByDocumentAndSequenceAsc(tenderId);

            boolean hasUsableContent = contents.stream().anyMatch(c ->
                    c.getProcessingStatus() == SegmentProcessingStatus.EXTRACTED
                            && c.getContentKind() != ContentKind.EMPTY_PAGE
                            && c.getContentKind() != ContentKind.EMPTY_WORKSHEET
                            && !c.getRawText().isBlank());

            ExtractionRunOutput rawOutput = hasUsableContent
                    ? extractionService.extractFromContents(contents)
                    : new ExtractionRunOutput(List.of(), List.of());

            ValidatedPumpExtraction validated = validationService.validateAndResolve(
                    rawOutput.drafts(), rawOutput.warnings(), hasUsableContent);

            persistenceService.replacePumpExtractionResults(tenderId, validated);
            return getPumpExtraction(tenderId, null);
        } finally {
            lock.unlock();
        }
    }

    @Transactional(readOnly = true)
    public PumpExtractionSnapshot getPumpExtraction(UUID tenderId, PumpCategory categoryFilter) {
        if (!tenderRepository.existsById(tenderId)) {
            throw new TenderNotFoundException(tenderId);
        }

        List<PumpRequirementEntity> pumps = categoryFilter == null
                ? pumpRequirementRepository.findByTenderIdWithSourceOrderByPumpCodeAsc(tenderId)
                : pumpRequirementRepository.findByTenderIdAndCategoryWithSourceOrderByPumpCodeAsc(tenderId, categoryFilter);

        List<UUID> pumpIds = pumps.stream().map(PumpRequirementEntity::getId).toList();
        Map<UUID, List<PumpParameterEntity>> paramsByPumpId = pumpIds.isEmpty()
                ? Map.of()
                : pumpParameterRepository.findByPumpRequirementIdInOrderByParameterGroupAscParameterNameAsc(pumpIds)
                        .stream()
                        .collect(Collectors.groupingBy(pp -> pp.getPumpRequirement().getId()));

        List<ExtractedValueEntity> values = extractedValueRepository
                .findByTenderIdAndTargetTypeInWithSource(tenderId, PUMP_TARGET_TYPES);
        Map<UUID, List<ExtractedValueEntity>> valuesByTargetId = values.stream()
                .collect(Collectors.groupingBy(ExtractedValueEntity::getTargetId));

        List<ValidationWarningEntity> warnings = validationWarningRepository
                .findByTenderIdAndTargetTypesWithSource(tenderId, PUMP_TARGET_TYPES);

        return new PumpExtractionSnapshot(tenderId, pumps, paramsByPumpId, valuesByTargetId, warnings);
    }

    public record PumpExtractionSnapshot(
            UUID tenderId,
            List<PumpRequirementEntity> pumps,
            Map<UUID, List<PumpParameterEntity>> parametersByPumpId,
            Map<UUID, List<ExtractedValueEntity>> valuesByTargetId,
            List<ValidationWarningEntity> warnings
    ) {
    }
}

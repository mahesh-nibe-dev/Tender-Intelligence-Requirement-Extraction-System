package com.analyzertensor.tis.corrigendum;

import com.analyzertensor.tis.classification.DocumentClassificationService;
import com.analyzertensor.tis.classification.DocumentClassificationService.DocumentClassificationResult;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.corrigendum.AmendmentAssociationService.AmendmentDraft;
import com.analyzertensor.tis.corrigendum.AmendmentAssociationService.AssociationOutput;
import com.analyzertensor.tis.corrigendum.CorrigendumIdentificationService.ClassifiedDocumentInput;
import com.analyzertensor.tis.corrigendum.CorrigendumIdentificationService.CorrigendumRecord;
import com.analyzertensor.tis.corrigendum.CorrigendumIdentificationService.IdentificationResult;
import com.analyzertensor.tis.corrigendum.CorrigendumIdentificationService.PendingResolutionWarning;
import com.analyzertensor.tis.corrigendum.PrecedenceResolutionService.ResolutionOutcome;
import com.analyzertensor.tis.persistence.entity.AmendmentItemEntity;
import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.persistence.entity.ValidationWarningEntity;
import com.analyzertensor.tis.persistence.repository.AmendmentItemRepository;
import com.analyzertensor.tis.persistence.repository.CorrigendumRepository;
import com.analyzertensor.tis.persistence.repository.ExtractedContentRepository;
import com.analyzertensor.tis.persistence.repository.ExtractedValueRepository;
import com.analyzertensor.tis.persistence.repository.PumpParameterRepository;
import com.analyzertensor.tis.persistence.repository.PumpRequirementRepository;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.persistence.repository.ValidationWarningRepository;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Performs transactional, idempotent Phase 5 corrigendum identification, amendment association,
 * precedence resolution, and full audit persistence without destroying baseline extracted evidence.
 */
@Service
public class CorrigendumResolutionPersistenceService {

    private static final Set<ExtractedValueTargetType> RESOLUTION_VALUE_TARGET_TYPES = EnumSet.of(
            ExtractedValueTargetType.PUMP_REQUIREMENT,
            ExtractedValueTargetType.PUMP_PARAMETER,
            ExtractedValueTargetType.PUMP_QUANTITY
    );

    private static final Set<WarningType> PHASE5_WARNING_TYPES = EnumSet.of(
            WarningType.UNMATCHED_CORRIGENDUM,
            WarningType.MISSING_PUBLICATION_DATE,
            WarningType.MISSING_REFERENCE_NUMBER,
            WarningType.EQUAL_PRECEDENCE_CONFLICT,
            WarningType.CONTRADICTORY_AMENDMENT,
            WarningType.WITHDRAWN_REQUIREMENT,
            WarningType.SUPERSESSION_CYCLE,
            WarningType.INVALID_RESOLUTION_TRANSITION,
            WarningType.CORRIGENDUM_CONFLICT
    );

    private final TenderRepository tenderRepository;
    private final TenderDocumentRepository tenderDocumentRepository;
    private final ExtractedContentRepository extractedContentRepository;
    private final PumpRequirementRepository pumpRequirementRepository;
    private final PumpParameterRepository pumpParameterRepository;
    private final ExtractedValueRepository extractedValueRepository;
    private final ValidationWarningRepository validationWarningRepository;
    private final CorrigendumRepository corrigendumRepository;
    private final AmendmentItemRepository amendmentItemRepository;
    private final com.analyzertensor.tis.persistence.repository.ResolutionDecisionRepository resolutionDecisionRepository;
    private final DocumentClassificationService classificationService;
    private final CorrigendumIdentificationService identificationService;
    private final AmendmentAssociationService associationService;
    private final PrecedenceResolutionService precedenceResolutionService;

    public CorrigendumResolutionPersistenceService(
            TenderRepository tenderRepository,
            TenderDocumentRepository tenderDocumentRepository,
            ExtractedContentRepository extractedContentRepository,
            PumpRequirementRepository pumpRequirementRepository,
            PumpParameterRepository pumpParameterRepository,
            ExtractedValueRepository extractedValueRepository,
            ValidationWarningRepository validationWarningRepository,
            CorrigendumRepository corrigendumRepository,
            AmendmentItemRepository amendmentItemRepository,
            com.analyzertensor.tis.persistence.repository.ResolutionDecisionRepository resolutionDecisionRepository,
            DocumentClassificationService classificationService,
            CorrigendumIdentificationService identificationService,
            AmendmentAssociationService associationService,
            PrecedenceResolutionService precedenceResolutionService) {
        this.tenderRepository = tenderRepository;
        this.tenderDocumentRepository = tenderDocumentRepository;
        this.extractedContentRepository = extractedContentRepository;
        this.pumpRequirementRepository = pumpRequirementRepository;
        this.pumpParameterRepository = pumpParameterRepository;
        this.extractedValueRepository = extractedValueRepository;
        this.validationWarningRepository = validationWarningRepository;
        this.corrigendumRepository = corrigendumRepository;
        this.amendmentItemRepository = amendmentItemRepository;
        this.resolutionDecisionRepository = resolutionDecisionRepository;
        this.classificationService = classificationService;
        this.identificationService = identificationService;
        this.associationService = associationService;
        this.precedenceResolutionService = precedenceResolutionService;
    }

    @Transactional
    public void resolveAndPersist(UUID tenderId) {
        TenderEntity tender = tenderRepository.findById(tenderId)
                .orElseThrow(() -> new TenderNotFoundException(tenderId));

        List<TenderDocumentEntity> documents = tenderDocumentRepository.findByTenderIdOrderByUploadedAtAsc(tenderId);
        List<ExtractedContentEntity> allContents =
                extractedContentRepository.findByTenderIdWithDocumentAndSourceOrderByDocumentAndSequenceAsc(tenderId);

        Map<UUID, List<ExtractedContentEntity>> contentsByDocId = new LinkedHashMap<>();
        for (TenderDocumentEntity doc : documents) {
            contentsByDocId.put(doc.getId(), new ArrayList<>());
        }
        for (ExtractedContentEntity content : allContents) {
            contentsByDocId.computeIfAbsent(content.getDocument().getId(), k -> new ArrayList<>()).add(content);
        }

        // 1. Classify documents and assign precedence ranks.
        List<ClassifiedDocumentInput> classifiedInputs = new ArrayList<>();
        Map<UUID, TenderDocumentEntity> docById = new LinkedHashMap<>();
        for (TenderDocumentEntity doc : documents) {
            docById.put(doc.getId(), doc);
            List<ExtractedContentEntity> docContents = contentsByDocId.getOrDefault(doc.getId(), List.of());
            DocumentClassificationResult cls = classificationService.classify(doc, docContents);
            doc.setDocumentRole(cls.role());
            doc.setPrecedenceRank(cls.precedenceRank());
            doc.setCorrigendumSequence(null);
            classifiedInputs.add(new ClassifiedDocumentInput(doc, cls, docContents));
        }

        // 2. Clean prior Phase 5 resolution artifacts idempotently while keeping baseline Phase 4 values intact.
        List<AmendmentItemEntity> priorAmendments =
                amendmentItemRepository.findByTenderIdWithCorrigendumAndSource(tenderId);
        Set<UUID> priorGeneratedValueIds = new HashSet<>();
        for (AmendmentItemEntity prior : priorAmendments) {
            if (prior.getGeneratedValueId() != null) {
                priorGeneratedValueIds.add(prior.getGeneratedValueId());
            }
        }

        List<PumpRequirementEntity> pumps = pumpRequirementRepository.findByTenderIdWithSourceOrderByPumpCodeAsc(tenderId);
        List<UUID> pumpIds = pumps.stream().map(PumpRequirementEntity::getId).toList();
        List<PumpParameterEntity> parameters = pumpIds.isEmpty()
                ? new ArrayList<>()
                : new ArrayList<>(pumpParameterRepository
                        .findByPumpRequirementIdInOrderByParameterGroupAscParameterNameAsc(pumpIds));

        for (PumpParameterEntity param : parameters) {
            if (param.getEffectiveValueId() != null && priorGeneratedValueIds.contains(param.getEffectiveValueId())) {
                param.setEffectiveValueId(null);
            }
        }
        pumpParameterRepository.flush();

        List<ExtractedValueEntity> existingValues = extractedValueRepository
                .findByTenderIdAndTargetTypeInWithSource(tenderId, RESOLUTION_VALUE_TARGET_TYPES);
        for (ExtractedValueEntity val : existingValues) {
            val.setCorrigendumId(null);
            if (!priorGeneratedValueIds.contains(val.getId())) {
                // Only clear supersession if it pointed to a generated Phase 5 value or came from Phase 5.
                val.setSupersedesValueId(null);
                val.setResolutionState(ResolutionState.ORIGINAL);
                if (val.getSourceReference() != null && val.getSourceReference().getDocument() != null) {
                    TenderDocumentEntity srcDoc = docById.get(val.getSourceReference().getDocument().getId());
                    if (srcDoc != null) {
                        val.setPrecedenceRank(srcDoc.getPrecedenceRank());
                    }
                }
            }
        }
        extractedValueRepository.flush();

        resolutionDecisionRepository.deleteByTenderId(tenderId);
        amendmentItemRepository.deleteByTenderId(tenderId);
        resolutionDecisionRepository.flush();
        amendmentItemRepository.flush();

        if (!priorGeneratedValueIds.isEmpty()) {
            extractedValueRepository.deleteAllByIdInBatch(priorGeneratedValueIds);
            extractedValueRepository.flush();
        }

        corrigendumRepository.deleteByTenderId(tenderId);
        corrigendumRepository.flush();

        // Remove previous Phase 5 warnings (keep Phase 4 baseline warnings unless corrigendum-specific AMBIGUOUS_ASSOCIATION).
        validationWarningRepository.deleteByTenderIdAndWarningTypeIn(tenderId, PHASE5_WARNING_TYPES);
        Set<UUID> corrigendumDocIds = classifiedInputs.stream()
                .filter(c -> c.classification().corrigendumLike())
                .map(c -> c.document().getId())
                .collect(Collectors.toSet());
        List<ValidationWarningEntity> existingWarnings = validationWarningRepository
                .findByTenderIdAndTargetTypesWithSource(tenderId,
                        EnumSet.of(ExtractedValueTargetType.PUMP_REQUIREMENT, ExtractedValueTargetType.TENDER_METADATA));
        List<ValidationWarningEntity> priorPhase5AmbiguousWarnings = existingWarnings.stream()
                .filter(w -> w.getWarningType() == WarningType.AMBIGUOUS_ASSOCIATION
                        && w.getPrimarySourceReference() != null
                        && corrigendumDocIds.contains(w.getPrimarySourceReference().getDocument().getId()))
                .toList();
        if (!priorPhase5AmbiguousWarnings.isEmpty()) {
            validationWarningRepository.deleteAll(priorPhase5AmbiguousWarnings);
        }
        validationWarningRepository.flush();

        // Refresh baseline value list after deleting prior generated Phase 5 values.
        List<ExtractedValueEntity> baselineValues = extractedValueRepository
                .findByTenderIdAndTargetTypeInWithSource(tenderId, RESOLUTION_VALUE_TARGET_TYPES);

        // 3. Identify corrigenda chronologically.
        IdentificationResult identification = identificationService.identify(tender, classifiedInputs);
        List<CorrigendumEntity> corrigendumEntities = new ArrayList<>();
        for (CorrigendumRecord rec : identification.corrigenda()) {
            CorrigendumEntity entity = rec.entity();
            entity.getDocument().setCorrigendumSequence(entity.getSequenceOrder());
            corrigendumEntities.add(entity);
        }
        if (!corrigendumEntities.isEmpty()) {
            corrigendumRepository.saveAll(corrigendumEntities);
            corrigendumRepository.flush();
        }
        tenderDocumentRepository.saveAll(documents);

        // 4. Parse & associate amendment items across corrigenda.
        Map<UUID, List<PumpParameterEntity>> paramsByPumpId = parameters.stream()
                .collect(Collectors.groupingBy(p -> p.getPumpRequirement().getId()));
        AssociationOutput association = associationService.parseAndAssociate(
                tender, identification.corrigenda(), pumps, paramsByPumpId);

        // 5. Resolve effective requirements and preserve immutable history.
        ResolutionOutcome outcome = precedenceResolutionService.resolve(
                tender, pumps, parameters, baselineValues, association.amendmentDrafts());

        if (!outcome.newlyCreatedParameters().isEmpty()) {
            pumpParameterRepository.saveAll(outcome.newlyCreatedParameters());
        }
        if (!outcome.newlyCreatedValues().isEmpty()) {
            extractedValueRepository.saveAll(outcome.newlyCreatedValues());
            extractedValueRepository.flush();
        }

        List<AmendmentItemEntity> amendmentEntities = association.amendmentDrafts().stream()
                .map(AmendmentDraft::entity)
                .toList();
        if (!amendmentEntities.isEmpty()) {
            amendmentItemRepository.saveAll(amendmentEntities);
        }
        if (!outcome.decisions().isEmpty()) {
            resolutionDecisionRepository.saveAll(outcome.decisions());
        }

        List<PendingResolutionWarning> allWarnings = new ArrayList<>();
        allWarnings.addAll(identification.warnings());
        allWarnings.addAll(association.warnings());
        allWarnings.addAll(outcome.warnings());

        if (!allWarnings.isEmpty()) {
            List<ValidationWarningEntity> warningEntities = allWarnings.stream()
                    .map(w -> new ValidationWarningEntity(
                            UUID.randomUUID(),
                            tender,
                            w.severity(),
                            w.warningType(),
                            w.targetType(),
                            w.targetId(),
                            w.message(),
                            w.detailsJson(),
                            w.primarySourceReference(),
                            w.secondarySourceReference()))
                    .toList();
            validationWarningRepository.saveAll(warningEntities);
        }

        pumpRequirementRepository.saveAll(pumps);
        pumpParameterRepository.saveAll(parameters);
        extractedValueRepository.saveAll(baselineValues);
    }
}

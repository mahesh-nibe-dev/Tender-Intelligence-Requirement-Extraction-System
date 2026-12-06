package com.analyzertensor.tis.reporting;

import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.ReportStatus;
import com.analyzertensor.tis.common.enums.ResolutionDecisionStatus;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.enums.SubmissionDateType;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.corrigendum.CorrigendumResolutionOrchestrator;
import com.analyzertensor.tis.corrigendum.CorrigendumResolutionOrchestrator.ResolutionSnapshot;
import com.analyzertensor.tis.extraction.bid.BidConditionExtractionOrchestrator;
import com.analyzertensor.tis.extraction.bid.BidConditionExtractionOrchestrator.BidExtractionSnapshot;
import com.analyzertensor.tis.extraction.pump.PumpExtractionOrchestrator;
import com.analyzertensor.tis.extraction.pump.PumpExtractionOrchestrator.PumpExtractionSnapshot;
import com.analyzertensor.tis.persistence.entity.AmendmentItemEntity;
import com.analyzertensor.tis.persistence.entity.BidConditionEntity;
import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.entity.ResolutionDecisionEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.persistence.entity.ValidationWarningEntity;
import com.analyzertensor.tis.persistence.repository.ExtractedContentRepository;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.persistence.repository.ValidationWarningRepository;
import com.analyzertensor.tis.reporting.TenderReport.CorrigendumHistory;
import com.analyzertensor.tis.reporting.TenderReport.DocumentInventoryItem;
import com.analyzertensor.tis.reporting.TenderReport.ExtractionSummary;
import com.analyzertensor.tis.reporting.TenderReport.ReportAmendment;
import com.analyzertensor.tis.reporting.TenderReport.ReportBidCondition;
import com.analyzertensor.tis.reporting.TenderReport.ReportBidConditionsSection;
import com.analyzertensor.tis.reporting.TenderReport.ReportCorrigendum;
import com.analyzertensor.tis.reporting.TenderReport.ReportDocumentRequirement;
import com.analyzertensor.tis.reporting.TenderReport.ReportPump;
import com.analyzertensor.tis.reporting.TenderReport.ReportPumpParameter;
import com.analyzertensor.tis.reporting.TenderReport.ReportQuantity;
import com.analyzertensor.tis.reporting.TenderReport.ReportResolutionDecision;
import com.analyzertensor.tis.reporting.TenderReport.ReportSourceCoordinates;
import com.analyzertensor.tis.reporting.TenderReport.ReportSourceSummary;
import com.analyzertensor.tis.reporting.TenderReport.ReportValue;
import com.analyzertensor.tis.reporting.TenderReport.ReportWarning;
import com.analyzertensor.tis.reporting.TenderReport.TenderOverview;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Strictly read-only assembler that unifies persisted tender documents, pumps, bid conditions,
 * corrigendum resolution decisions, extracted-value histories, warnings, and source traceability
 * into {@link TenderReport} without triggering extraction or mutating state.
 */
@Service
public class TenderReportAssembler {

    private static final String SCHEMA_VERSION = "1.0";
    private static final Set<ExtractedValueTargetType> ALL_WARNING_TARGETS = EnumSet.allOf(ExtractedValueTargetType.class);

    private final TenderRepository tenderRepository;
    private final TenderDocumentRepository tenderDocumentRepository;
    private final ExtractedContentRepository extractedContentRepository;
    private final ValidationWarningRepository validationWarningRepository;
    private final PumpExtractionOrchestrator pumpOrchestrator;
    private final BidConditionExtractionOrchestrator bidOrchestrator;
    private final CorrigendumResolutionOrchestrator resolutionOrchestrator;
    private final ObjectMapper objectMapper;

    public TenderReportAssembler(
            TenderRepository tenderRepository,
            TenderDocumentRepository tenderDocumentRepository,
            ExtractedContentRepository extractedContentRepository,
            ValidationWarningRepository validationWarningRepository,
            PumpExtractionOrchestrator pumpOrchestrator,
            BidConditionExtractionOrchestrator bidOrchestrator,
            CorrigendumResolutionOrchestrator resolutionOrchestrator,
            ObjectMapper objectMapper) {
        this.tenderRepository = tenderRepository;
        this.tenderDocumentRepository = tenderDocumentRepository;
        this.extractedContentRepository = extractedContentRepository;
        this.validationWarningRepository = validationWarningRepository;
        this.pumpOrchestrator = pumpOrchestrator;
        this.bidOrchestrator = bidOrchestrator;
        this.resolutionOrchestrator = resolutionOrchestrator;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public TenderReport assembleReport(UUID tenderId) {
        TenderEntity tender = tenderRepository.findById(tenderId)
                .orElseThrow(() -> new TenderNotFoundException(tenderId));

        List<TenderDocumentEntity> documents = tenderDocumentRepository.findByTenderIdOrderByUploadedAtAsc(tenderId);
        List<ExtractedContentEntity> contents =
                extractedContentRepository.findByTenderIdWithDocumentAndSourceOrderByDocumentAndSequenceAsc(tenderId);

        PumpExtractionSnapshot pumpSnapshot = pumpOrchestrator.getPumpExtraction(tenderId, null);
        BidExtractionSnapshot bidSnapshot = bidOrchestrator.getBidConditions(tenderId, null, null);
        ResolutionSnapshot resolutionSnapshot = resolutionOrchestrator.getResolutionSnapshot(tenderId);

        List<ValidationWarningEntity> allWarnings = validationWarningRepository
                .findByTenderIdAndTargetTypesWithSource(tenderId, ALL_WARNING_TARGETS);

        Map<UUID, ResolutionDecisionEntity> decisionByTargetId = new LinkedHashMap<>();
        for (ResolutionDecisionEntity d : resolutionSnapshot.decisions()) {
            decisionByTargetId.put(d.getTargetId(), d);
        }

        List<ReportWarning> warnings = allWarnings.stream()
                .map(w -> toReportWarning(w, decisionByTargetId))
                .toList();

        List<DocumentInventoryItem> inventory = buildDocumentInventory(documents, contents, warnings);
        List<ReportPump> pumps = buildPumps(pumpSnapshot, decisionByTargetId);
        ReportBidConditionsSection bidSection = buildBidSection(bidSnapshot);

        List<ReportResolutionDecision> allDecisions = resolutionSnapshot.decisions().stream()
                .map(this::toReportResolutionDecision)
                .toList();
        List<ReportResolutionDecision> unresolvedConflicts = allDecisions.stream()
                .filter(d -> d.resolutionStatus() == ResolutionDecisionStatus.CONFLICTING
                        || d.resolutionStatus() == ResolutionDecisionStatus.AMBIGUOUS)
                .toList();

        CorrigendumHistory corrigendumHistory = new CorrigendumHistory(
                resolutionSnapshot.corrigenda().stream().map(this::toReportCorrigendum).toList(),
                resolutionSnapshot.amendments().stream().map(this::toReportAmendment).toList(),
                allDecisions,
                unresolvedConflicts
        );

        TenderOverview overview = buildOverview(tender, resolutionSnapshot.corrigenda(), bidSnapshot.allConditions());
        ExtractionSummary summary = buildSummary(
                documents, pumps, pumpSnapshot, bidSnapshot, resolutionSnapshot, unresolvedConflicts, warnings);
        ReportStatus reportStatus = determineReportStatus(tender, documents, summary);

        return new TenderReport(
                SCHEMA_VERSION,
                reportStatus,
                Instant.now(),
                overview,
                inventory,
                pumps,
                bidSection,
                corrigendumHistory,
                warnings,
                summary
        );
    }

    private List<DocumentInventoryItem> buildDocumentInventory(
            List<TenderDocumentEntity> documents,
            List<ExtractedContentEntity> contents,
            List<ReportWarning> warnings) {
        Map<UUID, List<ExtractedContentEntity>> contentsByDoc = contents.stream()
                .collect(Collectors.groupingBy(c -> c.getDocument().getId()));

        Map<UUID, List<ReportWarning>> warningsByDoc = new LinkedHashMap<>();
        for (ReportWarning w : warnings) {
            if (w.primarySource() != null && w.primarySource().documentId() != null) {
                warningsByDoc.computeIfAbsent(w.primarySource().documentId(), k -> new ArrayList<>()).add(w);
            }
            if (w.secondarySource() != null && w.secondarySource().documentId() != null) {
                UUID secDocId = w.secondarySource().documentId();
                List<ReportWarning> list = warningsByDoc.computeIfAbsent(secDocId, k -> new ArrayList<>());
                if (list.stream().noneMatch(existing -> existing.warningId().equals(w.warningId()))) {
                    list.add(w);
                }
            }
        }

        List<DocumentInventoryItem> items = new ArrayList<>();
        for (TenderDocumentEntity doc : documents) {
            List<ExtractedContentEntity> docSegs = contentsByDoc.getOrDefault(doc.getId(), List.of());
            boolean ocrUsed = docSegs.stream().anyMatch(ExtractedContentEntity::isOcrUsed);
            Set<String> sheets = docSegs.stream()
                    .map(c -> c.getSourceReference().getSheetName())
                    .filter(s -> s != null && !s.isBlank())
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            Integer sheetCount = sheets.isEmpty() ? null : sheets.size();

            items.add(new DocumentInventoryItem(
                    doc.getId(),
                    doc.getOriginalFilename(),
                    doc.getFileExtension(),
                    doc.getContentType(),
                    doc.getFileSizeBytes(),
                    doc.getDocumentRole(),
                    doc.getPrecedenceRank(),
                    doc.getCorrigendumSequence(),
                    doc.getIngestionStatus(),
                    doc.getProcessingStatus(),
                    deriveDocExtractionStatus(doc, docSegs),
                    doc.getPageCount(),
                    sheetCount,
                    docSegs.size(),
                    ocrUsed,
                    doc.getProcessingError(),
                    doc.getFailureReason(),
                    warningsByDoc.getOrDefault(doc.getId(), List.of()),
                    doc.getUploadedAt(),
                    doc.getProcessedAt()
            ));
        }
        return items;
    }

    private List<ReportPump> buildPumps(
            PumpExtractionSnapshot snapshot,
            Map<UUID, ResolutionDecisionEntity> decisionByTargetId) {
        List<ReportPump> result = new ArrayList<>();
        for (PumpRequirementEntity pump : snapshot.pumps()) {
            ResolutionDecisionEntity pumpDecision = decisionByTargetId.get(pump.getId());
            boolean pumpWithdrawn = pumpDecision != null
                    && pumpDecision.getResolutionStatus() == ResolutionDecisionStatus.WITHDRAWN;

            List<ExtractedValueEntity> qtyVals = snapshot.valuesByTargetId().getOrDefault(pump.getId(), List.of());
            ReportQuantity quantity = buildQuantity(pump, qtyVals, pumpWithdrawn);

            List<PumpParameterEntity> params = snapshot.parametersByPumpId().getOrDefault(pump.getId(), List.of());
            List<ReportPumpParameter> paramModels = params.stream()
                    .map(pp -> buildPumpParam(
                            pp, snapshot.valuesByTargetId().getOrDefault(pp.getId(), List.of()), pumpWithdrawn))
                    .toList();

            boolean hasConflict = paramModels.stream().anyMatch(p -> !p.conflictingValues().isEmpty())
                    || !quantity.conflictingValues().isEmpty();
            String pumpResStatus = pumpWithdrawn ? "WITHDRAWN" : (hasConflict ? "CONFLICTING" : "ACTIVE");

            result.add(new ReportPump(
                    pump.getId(),
                    pump.getPumpCode(),
                    pump.getPumpName(),
                    pump.getPumpTag(),
                    pump.getPumpCategory(),
                    pump.getConfiguration(),
                    !pumpWithdrawn,
                    pumpResStatus,
                    pump.getClassificationConfidence(),
                    pump.getClassificationEvidence(),
                    quantity,
                    paramModels,
                    parseStringList(pump.getSpecialRequirements()),
                    toSourceSummary(pump.getPrimarySourceReference())
            ));
        }
        return result;
    }

    private ReportQuantity buildQuantity(
            PumpRequirementEntity pump,
            List<ExtractedValueEntity> qtyVals,
            boolean parentPumpWithdrawn) {
        List<ReportValue> all = qtyVals.stream().map(this::toReportValue).toList();
        List<ReportValue> conflicting = all.stream()
                .filter(v -> v.resolutionState() == ResolutionState.CONFLICTING)
                .toList();
        List<ReportValue> historical = all.stream()
                .filter(v -> v.resolutionState() != ResolutionState.EFFECTIVE)
                .toList();
        ReportValue effective = (parentPumpWithdrawn || !conflicting.isEmpty())
                ? null
                : all.stream()
                        .filter(v -> v.resolutionState() == ResolutionState.EFFECTIVE)
                        .findFirst()
                        .orElse(null);

        boolean qtyWithdrawn = parentPumpWithdrawn
                || all.stream().anyMatch(v -> v.resolutionState() == ResolutionState.WITHDRAWN);
        String resStatus = qtyWithdrawn
                ? "WITHDRAWN"
                : (!conflicting.isEmpty() ? "CONFLICTING"
                : (effective != null ? "EFFECTIVE" : (historical.isEmpty() ? "NOT_STATED" : "ORIGINAL_ONLY")));

        boolean unresolvedConflict = !conflicting.isEmpty();
        Integer reportedTotal = (qtyWithdrawn || unresolvedConflict) ? null : pump.getQuantityValue();
        Integer reportedWorking = (qtyWithdrawn || unresolvedConflict) ? null : pump.getWorkingCount();
        Integer reportedStandby = (qtyWithdrawn || unresolvedConflict) ? null : pump.getStandbyCount();

        return new ReportQuantity(
                reportedTotal,
                reportedWorking,
                reportedStandby,
                qtyWithdrawn ? ExtractionValueStatus.NOT_STATED
                        : (unresolvedConflict ? ExtractionValueStatus.CONFLICTING : pump.getQuantityStatus()),
                resStatus,
                pump.getQuantitySourceWording(),
                effective,
                conflicting,
                historical
        );
    }

    private ReportPumpParameter buildPumpParam(
            PumpParameterEntity param,
            List<ExtractedValueEntity> vals,
            boolean parentPumpWithdrawn) {
        List<ReportValue> all = vals.stream().map(this::toReportValue).toList();
        List<ReportValue> conflicting = all.stream()
                .filter(v -> v.resolutionState() == ResolutionState.CONFLICTING)
                .toList();
        boolean withdrawn = parentPumpWithdrawn
                || all.stream().anyMatch(v -> v.resolutionState() == ResolutionState.WITHDRAWN);

        ReportValue effective = (withdrawn || !conflicting.isEmpty())
                ? null
                : all.stream()
                        .filter(v -> v.resolutionState() == ResolutionState.EFFECTIVE)
                        .findFirst()
                        .orElse(null);

        List<ReportValue> historical = all.stream()
                .filter(v -> effective == null || !v.valueId().equals(effective.valueId()))
                .toList();

        ResolutionState state;
        if (withdrawn) {
            state = ResolutionState.WITHDRAWN;
        } else if (!conflicting.isEmpty() || param.getExtractionStatus() == ExtractionValueStatus.CONFLICTING) {
            state = ResolutionState.CONFLICTING;
        } else if (effective != null) {
            state = ResolutionState.EFFECTIVE;
        } else {
            state = ResolutionState.ORIGINAL;
        }

        ReportSourceSummary primarySource = effective != null && effective.sourceReference() != null
                ? new ReportSourceSummary(effective.documentId(), effective.documentName(), effective.sourceReference())
                : (vals.isEmpty() ? null : toSourceSummary(vals.get(0).getSourceReference()));

        return new ReportPumpParameter(
                param.getId(),
                param.getParameterGroup(),
                param.getParameterName(),
                param.getDisplayLabel(),
                param.getExtractionStatus(),
                state,
                withdrawn,
                effective,
                conflicting,
                historical,
                primarySource
        );
    }

    private ReportBidConditionsSection buildBidSection(BidExtractionSnapshot snapshot) {
        Map<UUID, List<BidConditionEntity>> childrenByParent = snapshot.allConditions().stream()
                .filter(c -> c.getParentCondition() != null)
                .collect(Collectors.groupingBy(c -> c.getParentCondition().getId()));

        List<BidConditionEntity> rootConditions = snapshot.allConditions().stream()
                .filter(c -> c.getParentCondition() == null)
                .toList();

        Map<BidConditionCategory, List<ReportBidCondition>> grouped = new EnumMap<>(BidConditionCategory.class);
        for (BidConditionEntity root : rootConditions) {
            ReportBidCondition model = toReportBidCondition(root, childrenByParent, snapshot.valuesByTargetId());
            grouped.computeIfAbsent(root.getCategory(), k -> new ArrayList<>()).add(model);
        }

        List<ReportDocumentRequirement> docReqs = snapshot.documentRequirements().stream()
                .map(dr -> new ReportDocumentRequirement(
                        dr.getId(),
                        dr.getRequirementCode(),
                        dr.getBidCondition() == null ? null : dr.getBidCondition().getId(),
                        dr.getDocumentName(),
                        dr.getPurpose(),
                        dr.getRequirementLevel(),
                        dr.getApplicableBidderCategory(),
                        dr.getRelatedCriterion(),
                        dr.getIssuingAuthority(),
                        dr.getSubmissionStage(),
                        dr.getClauseNumber(),
                        dr.getOriginalWording(),
                        dr.getExtractionStatus(),
                        dr.getConfidence(),
                        dr.getInterpretationNotes(),
                        toSourceSummary(dr.getPrimarySourceReference())
                ))
                .toList();

        return new ReportBidConditionsSection(rootConditions.size(), grouped, docReqs);
    }

    private ReportBidCondition toReportBidCondition(
            BidConditionEntity entity,
            Map<UUID, List<BidConditionEntity>> childrenByParent,
            Map<UUID, List<ExtractedValueEntity>> valuesByTargetId) {
        List<ExtractedValueEntity> vals = valuesByTargetId.getOrDefault(entity.getId(), List.of());
        List<ReportValue> all = vals.stream().map(this::toReportValue).toList();
        List<ReportValue> conflicting = all.stream()
                .filter(v -> v.resolutionState() == ResolutionState.CONFLICTING)
                .toList();
        boolean withdrawn = entity.getExtractionStatus() == BidConditionStatus.WITHDRAWN
                || all.stream().anyMatch(v -> v.resolutionState() == ResolutionState.WITHDRAWN);

        ReportValue effective = (withdrawn || !conflicting.isEmpty())
                ? null
                : all.stream()
                        .filter(v -> v.resolutionState() == ResolutionState.EFFECTIVE)
                        .findFirst()
                        .orElse(null);

        List<ReportValue> historical = all.stream()
                .filter(v -> effective == null || !v.valueId().equals(effective.valueId()))
                .toList();

        List<ReportBidCondition> childModels = childrenByParent.getOrDefault(entity.getId(), List.of()).stream()
                .map(child -> toReportBidCondition(child, childrenByParent, valuesByTargetId))
                .toList();

        return new ReportBidCondition(
                entity.getId(),
                entity.getConditionCode(),
                entity.getParentCondition() == null ? null : entity.getParentCondition().getId(),
                entity.getCategory(),
                entity.getSubType(),
                entity.getTitle(),
                entity.getOriginalText(),
                entity.getStructuredSummary(),
                entity.getRequirementLevel(),
                entity.getApplicability(),
                entity.getLogicalOperator(),
                entity.getGroupOrder(),
                entity.getThresholdOperator(),
                entity.getThresholdWording(),
                withdrawn ? null : entity.getAmountNumeric(),
                withdrawn ? null : entity.getCurrencyCode(),
                withdrawn ? null : entity.getNormalizedAmount(),
                withdrawn ? null : entity.getPercentageValue(),
                entity.getDurationValue(),
                entity.getDurationUnit(),
                entity.getRequiredCount(),
                entity.getFinancialYearRange(),
                entity.getEventDateType(),
                withdrawn ? null : entity.getEventTimestampText(),
                entity.getLocationText(),
                entity.getPaymentMethods(),
                entity.getExceptionsExemptions(),
                entity.getClauseNumber(),
                entity.getExtractionStatus(),
                withdrawn,
                entity.getConfidence(),
                entity.getInterpretationNotes(),
                effective,
                conflicting,
                historical,
                childModels.isEmpty() ? null : childModels,
                toSourceSummary(entity.getPrimarySourceReference())
        );
    }

    private TenderOverview buildOverview(
            TenderEntity tender,
            List<CorrigendumEntity> corrigenda,
            List<BidConditionEntity> bidConditions) {
        List<String> pubDates = corrigenda.stream()
                .map(CorrigendumEntity::getIssueDate)
                .filter(Objects::nonNull)
                .map(Object::toString)
                .distinct()
                .toList();

        return new TenderOverview(
                tender.getId(),
                tender.getTenderReferenceNumber(),
                tender.getTitle(),
                tender.getIssuingAuthority(),
                tender.getStatus(),
                tender.getProcessingStage(),
                pubDates.isEmpty() ? null : pubDates,
                findEffectiveEventDate(bidConditions,
                        SubmissionDateType.REVISED_SUBMISSION_DEADLINE, SubmissionDateType.SUBMISSION_DEADLINE),
                findEffectiveEventDate(bidConditions, SubmissionDateType.TECHNICAL_BID_OPENING),
                findEffectiveEventDate(bidConditions, SubmissionDateType.FINANCIAL_BID_OPENING),
                findEffectiveEventDate(bidConditions, SubmissionDateType.PRE_BID_MEETING),
                findEffectiveEventDate(bidConditions, SubmissionDateType.CLARIFICATION_DEADLINE),
                tender.getCreatedAt(),
                tender.getUpdatedAt(),
                tender.getCompletedAt()
        );
    }

    private ExtractionSummary buildSummary(
            List<TenderDocumentEntity> documents,
            List<ReportPump> pumps,
            PumpExtractionSnapshot pumpSnapshot,
            BidExtractionSnapshot bidSnapshot,
            ResolutionSnapshot resolutionSnapshot,
            List<ReportResolutionDecision> unresolvedDecisionConflicts,
            List<ReportWarning> warnings) {
        int totalDocs = documents.size();
        int processedDocs = 0;
        int failedDocs = 0;
        int pendingDocs = 0;
        for (TenderDocumentEntity d : documents) {
            if (isFailedDocument(d)) {
                failedDocs++;
            } else if (d.getIngestionStatus() == IngestionStatus.DUPLICATE_SKIPPED) {
                // Skipped duplicate is neither pending nor processed.
            } else if (d.getProcessingStatus() == DocumentProcessingStatus.PROCESSED) {
                processedDocs++;
            } else {
                pendingDocs++;
            }
        }

        int identifiedPumps = pumps.size();
        int activePumps = (int) pumps.stream().filter(ReportPump::active).count();
        int withdrawnPumps = identifiedPumps - activePumps;

        int totalParams = pumpSnapshot.parametersByPumpId().values().stream()
                .mapToInt(List::size)
                .sum();

        int rootBidConditions = (int) bidSnapshot.allConditions().stream()
                .filter(c -> c.getParentCondition() == null)
                .count();

        Set<UUID> conflictTargetIds = new LinkedHashSet<>();
        for (ReportResolutionDecision d : unresolvedDecisionConflicts) {
            if (d.targetId() != null) {
                conflictTargetIds.add(d.targetId());
            }
        }
        for (ReportPump pump : pumps) {
            if (!pump.quantity().conflictingValues().isEmpty()) {
                conflictTargetIds.add(pump.pumpId());
            }
            for (ReportPumpParameter pp : pump.parameters()) {
                if (pp.resolutionState() == ResolutionState.CONFLICTING || !pp.conflictingValues().isEmpty()) {
                    conflictTargetIds.add(pp.parameterId());
                }
            }
        }
        for (BidConditionEntity bc : bidSnapshot.allConditions()) {
            if (bc.getExtractionStatus() == BidConditionStatus.CONFLICTING
                    || bc.getExtractionStatus() == BidConditionStatus.REQUIRES_REVIEW
                    || bc.getExtractionStatus() == BidConditionStatus.AMBIGUOUS) {
                conflictTargetIds.add(bc.getId());
            }
        }

        int criticalWarnings = (int) warnings.stream()
                .filter(w -> w.severity() == WarningSeverity.CRITICAL)
                .count();

        return new ExtractionSummary(
                totalDocs,
                processedDocs,
                pendingDocs,
                failedDocs,
                identifiedPumps,
                activePumps,
                withdrawnPumps,
                totalParams,
                rootBidConditions,
                bidSnapshot.documentRequirements().size(),
                resolutionSnapshot.corrigenda().size(),
                resolutionSnapshot.amendments().size(),
                resolutionSnapshot.decisions().size(),
                conflictTargetIds.size(),
                warnings.size(),
                criticalWarnings
        );
    }

    private ReportStatus determineReportStatus(
            TenderEntity tender,
            List<TenderDocumentEntity> documents,
            ExtractionSummary summary) {
        boolean anyProcessing = tender.getStatus() == TenderStatus.PROCESSING
                || documents.stream().anyMatch(d -> !isFailedDocument(d)
                && d.getIngestionStatus() != IngestionStatus.DUPLICATE_SKIPPED
                && d.getProcessingStatus() == DocumentProcessingStatus.PROCESSING);
        if (anyProcessing) {
            return ReportStatus.PROCESSING;
        }
        if (tender.getStatus() == TenderStatus.FAILED
                || (summary.totalUploadedDocuments() > 0 && summary.failedDocuments() == summary.totalUploadedDocuments())) {
            return ReportStatus.FAILED;
        }
        if (summary.totalUploadedDocuments() == 0
                || summary.pendingDocuments() > 0
                || summary.failedDocuments() > 0
                || summary.unresolvedConflicts() > 0) {
            return ReportStatus.PARTIAL;
        }
        return ReportStatus.COMPLETE;
    }

    private boolean isFailedDocument(TenderDocumentEntity doc) {
        return doc.getProcessingStatus() == DocumentProcessingStatus.FAILED
                || doc.getIngestionStatus() == IngestionStatus.FAILED
                || doc.getIngestionStatus() == IngestionStatus.UNSUPPORTED;
    }

    private String findEffectiveEventDate(
            List<BidConditionEntity> bidConditions,
            SubmissionDateType... preferredOrder) {
        for (SubmissionDateType type : preferredOrder) {
            for (BidConditionEntity bc : bidConditions) {
                if (bc.getEventDateType() == type
                        && bc.getExtractionStatus() != BidConditionStatus.WITHDRAWN
                        && bc.getExtractionStatus() != BidConditionStatus.CONFLICTING
                        && bc.getEventTimestampText() != null) {
                    return bc.getEventTimestampText();
                }
            }
        }
        return null;
    }

    private String deriveDocExtractionStatus(TenderDocumentEntity doc, List<ExtractedContentEntity> segs) {
        if (isFailedDocument(doc)) {
            return "FAILED";
        }
        if (doc.getIngestionStatus() == IngestionStatus.DUPLICATE_SKIPPED) {
            return "DUPLICATE_SKIPPED";
        }
        if (doc.getProcessingStatus() == DocumentProcessingStatus.PENDING
                || doc.getProcessingStatus() == DocumentProcessingStatus.PROCESSING) {
            return doc.getProcessingStatus().name();
        }
        return segs.isEmpty() ? "NO_CONTENT" : "EXTRACTED";
    }

    private ReportCorrigendum toReportCorrigendum(CorrigendumEntity entity) {
        return new ReportCorrigendum(
                entity.getId(),
                entity.getDocument().getId(),
                entity.getDocument().getOriginalFilename(),
                entity.getCorrigendumType(),
                entity.getCorrigendumNumber(),
                entity.getIssueDate(),
                entity.getSequenceOrder(),
                entity.getTitle(),
                entity.getClassificationConfidence(),
                entity.getClassificationEvidence(),
                toSourceCoordinates(entity.getSourceReference())
        );
    }

    private ReportAmendment toReportAmendment(AmendmentItemEntity item) {
        return new ReportAmendment(
                item.getId(),
                item.getCorrigendum().getId(),
                item.getAmendmentAction(),
                item.getTargetType(),
                item.getTargetId(),
                item.getTargetPumpTag(),
                item.getTargetPumpName(),
                item.getTargetParameterName(),
                item.getTargetClauseReference(),
                item.getOriginalTextExcerpt(),
                item.getRevisedRawValue(),
                item.getRevisedNormalizedValue(),
                item.getRevisedUnit(),
                item.getClarificationNotes(),
                item.getAssociationStatus(),
                item.getAssociationConfidence(),
                item.getAssociationEvidence(),
                item.getGeneratedValueId(),
                toSourceCoordinates(item.getSourceReference())
        );
    }

    private ReportResolutionDecision toReportResolutionDecision(ResolutionDecisionEntity d) {
        return new ReportResolutionDecision(
                d.getId(),
                d.getTargetType(),
                d.getTargetId(),
                d.getLogicalRequirementLabel(),
                d.getResolutionStatus(),
                d.getRuleApplied(),
                d.getSelectedEffectiveValueId(),
                d.getPreviousEffectiveValueId(),
                parseUuidList(d.getCandidateValueIdsJson()),
                d.getPrecedenceComparison(),
                d.getAmendmentRelationship(),
                d.getExplanation(),
                d.getAmbiguityNotes(),
                d.getResolvedAt()
        );
    }

    private ReportWarning toReportWarning(
            ValidationWarningEntity w,
            Map<UUID, ResolutionDecisionEntity> decisionByTargetId) {
        ResolutionDecisionEntity relDecision = w.getTargetId() != null ? decisionByTargetId.get(w.getTargetId()) : null;
        String resStatus = relDecision != null ? relDecision.getResolutionStatus().name() : null;
        return new ReportWarning(
                w.getId(),
                w.getSeverity(),
                w.getWarningType(),
                w.getTargetType(),
                w.getTargetId(),
                w.getMessage(),
                resStatus,
                toSourceSummary(w.getPrimarySourceReference()),
                toSourceSummary(w.getSecondarySourceReference())
        );
    }

    private ReportValue toReportValue(ExtractedValueEntity val) {
        TenderDocumentEntity doc = val.getSourceReference() != null ? val.getSourceReference().getDocument() : null;
        return new ReportValue(
                val.getId(),
                val.getRawValue(),
                val.getNormalizedValue(),
                val.getNormalizedNumeric(),
                val.getUnitOriginal(),
                val.getUnitNormalized(),
                val.getExtractionStatus(),
                val.getResolutionState(),
                val.getPrecedenceRank(),
                val.getCorrigendumId(),
                val.getSupersedesValueId(),
                val.getConfidence(),
                val.getEvidenceText(),
                val.getInterpretationNotes(),
                doc != null ? doc.getId() : null,
                doc != null ? doc.getOriginalFilename() : null,
                toSourceCoordinates(val.getSourceReference())
        );
    }

    private ReportSourceSummary toSourceSummary(SourceReferenceEntity sr) {
        if (sr == null) {
            return null;
        }
        TenderDocumentEntity doc = sr.getDocument();
        return new ReportSourceSummary(
                doc != null ? doc.getId() : null,
                doc != null ? doc.getOriginalFilename() : null,
                toSourceCoordinates(sr)
        );
    }

    private ReportSourceCoordinates toSourceCoordinates(SourceReferenceEntity sr) {
        if (sr == null) {
            return null;
        }
        return new ReportSourceCoordinates(
                sr.getId(),
                sr.getSourceType(),
                sr.getPageNumber(),
                sr.getSheetName(),
                sr.getSectionName(),
                sr.getTableIndex(),
                sr.getRowIndex(),
                sr.getColumnIndex(),
                sr.getCellCoordinate(),
                sr.getExtractionConfidence(),
                sr.getRawExcerpt()
        );
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of(json);
        }
    }

    private List<UUID> parseUuidList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }
}

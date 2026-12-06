package com.analyzertensor.tis.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.analyzertensor.tis.reporting.TenderReport.ReportBidCondition;
import com.analyzertensor.tis.reporting.TenderReport.ReportPump;
import com.analyzertensor.tis.reporting.TenderReport.ReportPumpParameter;
import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.BidderApplicability;
import com.analyzertensor.tis.common.enums.ComparisonOperator;
import com.analyzertensor.tis.common.enums.CorrigendumType;
import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.LogicalOperator;
import com.analyzertensor.tis.common.enums.ParameterGroup;
import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.common.enums.ReportStatus;
import com.analyzertensor.tis.common.enums.RequirementLevel;
import com.analyzertensor.tis.common.enums.ResolutionDecisionStatus;
import com.analyzertensor.tis.common.enums.ResolutionRule;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.common.enums.SubmissionDateType;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.corrigendum.CorrigendumResolutionOrchestrator;
import com.analyzertensor.tis.corrigendum.CorrigendumResolutionOrchestrator.ResolutionSnapshot;
import com.analyzertensor.tis.extraction.bid.BidConditionExtractionOrchestrator;
import com.analyzertensor.tis.extraction.bid.BidConditionExtractionOrchestrator.BidExtractionSnapshot;
import com.analyzertensor.tis.extraction.pump.PumpExtractionOrchestrator;
import com.analyzertensor.tis.extraction.pump.PumpExtractionOrchestrator.PumpExtractionSnapshot;
import com.analyzertensor.tis.persistence.entity.BidConditionEntity;
import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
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
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TenderReportAssemblerUnitTest {

    private final TenderRepository tenderRepo = mock(TenderRepository.class);
    private final TenderDocumentRepository docRepo = mock(TenderDocumentRepository.class);
    private final ExtractedContentRepository contentRepo = mock(ExtractedContentRepository.class);
    private final ValidationWarningRepository warningRepo = mock(ValidationWarningRepository.class);
    private final PumpExtractionOrchestrator pumpOrchestrator = mock(PumpExtractionOrchestrator.class);
    private final BidConditionExtractionOrchestrator bidOrchestrator = mock(BidConditionExtractionOrchestrator.class);
    private final CorrigendumResolutionOrchestrator resolutionOrchestrator = mock(CorrigendumResolutionOrchestrator.class);

    private final TenderReportAssembler assembler = new TenderReportAssembler(
            tenderRepo, docRepo, contentRepo, warningRepo,
            pumpOrchestrator, bidOrchestrator, resolutionOrchestrator, new ObjectMapper()
    );

    @Test
    void separatesEffectiveSupersededConflictingWithdrawnAndOriginalValuesAndCalculatesSummary() {
        UUID tenderId = UUID.randomUUID();
        Instant now = Instant.now();
        // Nullable ref number & authority to verify missing optional overview fields stay null
        TenderEntity tender = new TenderEntity(tenderId, null, "Pump Station Report Test", null,
                TenderStatus.COMPLETED_WITH_WARNINGS, now, now);

        TenderDocumentEntity specDoc = doc(tender, "Spec.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4,
                IngestionStatus.PROCESSED, DocumentProcessingStatus.PROCESSED, 3);
        TenderDocumentEntity corrDoc = doc(tender, "Corrigendum_1.pdf", DocumentRole.CORRIGENDUM, (short) 1,
                IngestionStatus.PROCESSED, DocumentProcessingStatus.PROCESSED, 1);

        CorrigendumEntity corr = new CorrigendumEntity(UUID.randomUUID(), tender, corrDoc,
                CorrigendumType.CORRIGENDUM, "1", LocalDate.of(2026, 2, 10), 1,
                "Corrigendum 1", BigDecimal.ONE, "header", null);

        // Pump 1 (active): Flow has EFFECTIVE + SUPERSEDED; Head has CONFLICTING; Speed has ORIGINAL-only (never effective!)
        SourceReferenceEntity srSpec = ref(tender, specDoc, SourceType.PDF_TEXT, 2, null, "Flow Rate: 100 m3/h");
        SourceReferenceEntity srCorr = ref(tender, corrDoc, SourceType.PDF_TEXT, 1, null, "Flow revised to 150 m3/h");

        PumpRequirementEntity activePump = new PumpRequirementEntity(
                UUID.randomUUID(), tender, "PUMP-001", "Raw Water Pump", "PMP-101",
                PumpCategory.CENTRIFUGAL, "Horizontal", 2, ExtractionValueStatus.EXTRACTED, 1, 1, "1W + 1S",
                new BigDecimal("0.9500"), "spec", null, srSpec);

        PumpParameterEntity flowParam = new PumpParameterEntity(
                UUID.randomUUID(), activePump, ParameterGroup.HYDRAULIC, "flow_rate", "Flow Rate",
                null, ExtractionValueStatus.EXTRACTED);
        ExtractedValueEntity flowSup = val(tender, srSpec, ExtractedValueTargetType.PUMP_PARAMETER, flowParam.getId(),
                "100 m3/h", "100 m3/h", ResolutionState.SUPERSEDED, (short) 4, null);
        ExtractedValueEntity flowEff = val(tender, srCorr, ExtractedValueTargetType.PUMP_PARAMETER, flowParam.getId(),
                "150 m3/h", "150 m3/h", ResolutionState.EFFECTIVE, (short) 1, flowSup.getId());
        flowParam.setEffectiveValueId(flowEff.getId());

        PumpParameterEntity headParam = new PumpParameterEntity(
                UUID.randomUUID(), activePump, ParameterGroup.HYDRAULIC, "total_head", "Total Head",
                null, ExtractionValueStatus.CONFLICTING);
        ExtractedValueEntity headC1 = val(tender, srSpec, ExtractedValueTargetType.PUMP_PARAMETER, headParam.getId(),
                "40 m", "40 m", ResolutionState.CONFLICTING, (short) 4, null);
        ExtractedValueEntity headC2 = val(tender, srSpec, ExtractedValueTargetType.PUMP_PARAMETER, headParam.getId(),
                "48 m", "48 m", ResolutionState.CONFLICTING, (short) 4, null);

        PumpParameterEntity speedParam = new PumpParameterEntity(
                UUID.randomUUID(), activePump, ParameterGroup.MECHANICAL, "speed", "Speed",
                null, ExtractionValueStatus.EXTRACTED);
        ExtractedValueEntity speedOrigOnly = val(tender, srSpec, ExtractedValueTargetType.PUMP_PARAMETER, speedParam.getId(),
                "1450 rpm", "1450 rpm", ResolutionState.ORIGINAL, (short) 4, null);

        // Pump 2 (WITHDRAWN whole pump)
        PumpRequirementEntity withdrawnPump = new PumpRequirementEntity(
                UUID.randomUUID(), tender, "PUMP-002", "Standby Dosing Pump", "PMP-901",
                PumpCategory.DOSING_METERING, null, 1, ExtractionValueStatus.EXTRACTED, null, null, "1 No.",
                new BigDecimal("0.9000"), "spec", null, srSpec);
        ResolutionDecisionEntity withdrawDecision = new ResolutionDecisionEntity(
                UUID.randomUUID(), tender, ExtractedValueTargetType.PUMP_REQUIREMENT, withdrawnPump.getId(),
                "Standby Dosing Pump", ResolutionDecisionStatus.WITHDRAWN, ResolutionRule.EXPLICIT_WITHDRAWAL,
                null, null, "[]", "corr rank 1", "withdrawn", "Pump withdrawn in Corrigendum 1", null, now);

        ResolutionDecisionEntity conflictDecision = new ResolutionDecisionEntity(
                UUID.randomUUID(), tender, ExtractedValueTargetType.PUMP_PARAMETER, headParam.getId(),
                "Raw Water Pump :: Total Head", ResolutionDecisionStatus.CONFLICTING,
                ResolutionRule.EQUAL_PRECEDENCE_CONFLICT, null, null,
                "[\"" + headC1.getId() + "\",\"" + headC2.getId() + "\"]",
                "40 m vs 48 m", "conflict", "Equal rank specs conflict", null, now);

        // Bid condition: compound OR root + 1 child + withdrawn condition
        BidConditionEntity rootExp = new BidConditionEntity(
                UUID.randomUUID(), tender, null, "COND-001", BidConditionCategory.EXPERIENCE,
                "COMPOUND_OR", "Experience OR Group", "Either 1 work >= 8 Cr OR 2 works", "OR group",
                RequirementLevel.MANDATORY, BidderApplicability.ALL_BIDDERS, LogicalOperator.OR, 0,
                ComparisonOperator.NOT_STATED, null, null, null, null, null, 5, "YEARS", null,
                null, null, null, null, null, null, "3.1", BidConditionStatus.EXTRACTED,
                new BigDecimal("0.92"), "clause", null, null, srSpec);
        BidConditionEntity childExp = new BidConditionEntity(
                UUID.randomUUID(), tender, rootExp, "COND-001.1", BidConditionCategory.EXPERIENCE,
                "SIMILAR_WORK_PROJECTS", "Similar Work (SINGLE_PROJECT)", "1 work >= 8 Cr", "1 work",
                RequirementLevel.MANDATORY, BidderApplicability.ALL_BIDDERS, LogicalOperator.OR, 1,
                ComparisonOperator.GTE, "Count=1", new BigDecimal("8"), "INR", new BigDecimal("80000000.00"),
                null, null, null, 1, null, null, null, null, null, null, "3.1",
                BidConditionStatus.EXTRACTED, new BigDecimal("0.92"), "opt 1", null, null, srSpec);
        BidConditionEntity withdrawnBidCond = new BidConditionEntity(
                UUID.randomUUID(), tender, null, "COND-002", BidConditionCategory.SUBMISSION_DEADLINE,
                "SUBMISSION_DEADLINE", "Withdrawn Pre-Bid", "Old deadline", "Withdrawn",
                RequirementLevel.MANDATORY, BidderApplicability.ALL_BIDDERS, LogicalOperator.NONE, 0,
                ComparisonOperator.LTE, null, null, null, null, null, null, null, null, null,
                SubmissionDateType.SUBMISSION_DEADLINE, "2026-12-01T15:00+05:30", null, null, null, "1.1",
                BidConditionStatus.WITHDRAWN, new BigDecimal("0.90"), "withdrawn", null, null, srSpec);

        ValidationWarningEntity critWarning = new ValidationWarningEntity(
                UUID.randomUUID(), tender, WarningSeverity.CRITICAL, WarningType.EQUAL_PRECEDENCE_CONFLICT,
                ExtractedValueTargetType.PUMP_PARAMETER, headParam.getId(), "Conflicting head 40 vs 48 m",
                null, srSpec, srSpec);

        when(tenderRepo.findById(tenderId)).thenReturn(Optional.of(tender));
        when(docRepo.findByTenderIdOrderByUploadedAtAsc(tenderId)).thenReturn(List.of(specDoc, corrDoc));
        when(contentRepo.findByTenderIdWithDocumentAndSourceOrderByDocumentAndSequenceAsc(tenderId)).thenReturn(List.of());
        when(pumpOrchestrator.getPumpExtraction(tenderId, null)).thenReturn(new PumpExtractionSnapshot(
                tenderId,
                List.of(activePump, withdrawnPump),
                Map.of(activePump.getId(), List.of(flowParam, headParam, speedParam)),
                Map.of(
                        flowParam.getId(), List.of(flowEff, flowSup),
                        headParam.getId(), List.of(headC1, headC2),
                        speedParam.getId(), List.of(speedOrigOnly)
                ),
                List.of(critWarning)
        ));
        when(bidOrchestrator.getBidConditions(tenderId, null, null)).thenReturn(new BidExtractionSnapshot(
                tenderId,
                List.of(rootExp, childExp, withdrawnBidCond),
                List.of(rootExp, childExp, withdrawnBidCond),
                List.of(),
                Map.of(),
                List.of()
        ));
        when(resolutionOrchestrator.getResolutionSnapshot(tenderId)).thenReturn(new ResolutionSnapshot(
                tenderId,
                List.of(specDoc, corrDoc),
                List.of(corr),
                List.of(),
                List.of(withdrawDecision, conflictDecision),
                List.of(activePump, withdrawnPump),
                List.of(),
                List.of(flowEff, flowSup, headC1, headC2),
                List.of(critWarning)
        ));
        when(warningRepo.findByTenderIdAndTargetTypesWithSource(tenderId, EnumSet.allOf(ExtractedValueTargetType.class)))
                .thenReturn(List.of(critWarning));

        TenderReport report = assembler.assembleReport(tenderId);

        // PARTIAL because there is an unresolved conflict!
        assertThat(report.reportStatus()).isEqualTo(ReportStatus.PARTIAL);
        assertThat(report.tenderOverview().tenderReferenceNumber()).isNull();
        assertThat(report.tenderOverview().issuingAuthority()).isNull();
        // Withdrawn deadline must NOT populate active overview submissionDeadline
        assertThat(report.tenderOverview().submissionDeadline()).isNull();
        assertThat(report.tenderOverview().publicationDates()).containsExactly("2026-02-10");

        // Verify Pump 1 parameter states
        ReportPump p1 = report.pumpRequirements().get(0);
        assertThat(p1.active()).isTrue();
        ReportPumpParameter flowDto = p1.parameters().get(0);
        assertThat(flowDto.effectiveValue().rawValue()).isEqualTo("150 m3/h");
        assertThat(flowDto.primarySource()).isNotNull();
        assertThat(flowDto.primarySource().documentName()).isEqualTo("Corrigendum_1.pdf");
        assertThat(flowDto.historicalValues()).extracting(v -> v.rawValue()).containsExactly("100 m3/h");
        assertThat(flowDto.historicalValues().get(0).resolutionState()).isEqualTo(ResolutionState.SUPERSEDED);

        ReportPumpParameter headDto = p1.parameters().get(1);
        assertThat(headDto.effectiveValue()).isNull();
        assertThat(headDto.resolutionState()).isEqualTo(ResolutionState.CONFLICTING);
        assertThat(headDto.conflictingValues()).hasSize(2);
        assertThat(headDto.primarySource()).isNotNull();

        // ORIGINAL value is NOT elevated to effectiveValue when unverified
        ReportPumpParameter speedDto = p1.parameters().get(2);
        assertThat(speedDto.effectiveValue()).isNull();
        assertThat(speedDto.resolutionState()).isEqualTo(ResolutionState.ORIGINAL);
        assertThat(speedDto.historicalValues()).hasSize(1);
        assertThat(speedDto.primarySource().sourceReference().pageNumber()).isEqualTo(2);

        // Verify Pump 2 is WITHDRAWN & inactive with null active quantity
        ReportPump p2 = report.pumpRequirements().get(1);
        assertThat(p2.active()).isFalse();
        assertThat(p2.resolutionStatus()).isEqualTo("WITHDRAWN");
        assertThat(p2.quantity().total()).isNull();
        assertThat(p2.quantity().effectiveValue()).isNull();

        // Compound bid condition preserved + withdrawn bid condition cleared of active timestamp
        List<ReportBidCondition> expList = report.bidConditions().conditionsByCategory().get(BidConditionCategory.EXPERIENCE);
        assertThat(expList).hasSize(1);
        assertThat(expList.get(0).childConditions()).hasSize(1);
        ReportBidCondition sub = report.bidConditions().conditionsByCategory().get(BidConditionCategory.SUBMISSION_DEADLINE).get(0);
        assertThat(sub.withdrawn()).isTrue();
        assertThat(sub.eventTimestampText()).isNull();

        // Exact calculated summary counts
        assertThat(report.extractionSummary().totalUploadedDocuments()).isEqualTo(2);
        assertThat(report.extractionSummary().processedDocuments()).isEqualTo(2);
        assertThat(report.extractionSummary().identifiedPumps()).isEqualTo(2);
        assertThat(report.extractionSummary().activePumps()).isEqualTo(1);
        assertThat(report.extractionSummary().withdrawnPumps()).isEqualTo(1);
        assertThat(report.extractionSummary().extractedPumpParameters()).isEqualTo(3);
        assertThat(report.extractionSummary().extractedBidConditions()).isEqualTo(2);
        assertThat(report.extractionSummary().corrigendaIdentified()).isEqualTo(1);
        assertThat(report.extractionSummary().unresolvedConflicts()).isEqualTo(1);
        assertThat(report.extractionSummary().criticalWarnings()).isEqualTo(1);
    }

    @Test
    void computesReportStatusesHonestlyForProcessingFailedAndCompleteTenders() {
        UUID tenderId = UUID.randomUUID();
        Instant now = Instant.now();

        TenderEntity procTender = new TenderEntity(tenderId, "REF-1", "Title", "Auth",
                TenderStatus.PROCESSING, now, now);
        when(tenderRepo.findById(tenderId)).thenReturn(Optional.of(procTender));
        when(docRepo.findByTenderIdOrderByUploadedAtAsc(tenderId)).thenReturn(List.of());
        when(contentRepo.findByTenderIdWithDocumentAndSourceOrderByDocumentAndSequenceAsc(tenderId)).thenReturn(List.of());
        when(pumpOrchestrator.getPumpExtraction(tenderId, null)).thenReturn(
                new PumpExtractionSnapshot(tenderId, List.of(), Map.of(), Map.of(), List.of()));
        when(bidOrchestrator.getBidConditions(tenderId, null, null)).thenReturn(
                new BidExtractionSnapshot(tenderId, List.of(), List.of(), List.of(), Map.of(), List.of()));
        when(resolutionOrchestrator.getResolutionSnapshot(tenderId)).thenReturn(
                new ResolutionSnapshot(tenderId, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()));
        when(warningRepo.findByTenderIdAndTargetTypesWithSource(tenderId, EnumSet.allOf(ExtractedValueTargetType.class)))
                .thenReturn(List.of());

        assertThat(assembler.assembleReport(tenderId).reportStatus()).isEqualTo(ReportStatus.PROCESSING);

        TenderEntity completedTender = new TenderEntity(tenderId, "REF-1", "Title", "Auth",
                TenderStatus.COMPLETED, now, now);
        TenderDocumentEntity failedDoc = doc(completedTender, "corrupt.pdf", DocumentRole.UNKNOWN, null,
                IngestionStatus.FAILED, DocumentProcessingStatus.FAILED, null);
        when(tenderRepo.findById(tenderId)).thenReturn(Optional.of(completedTender));
        when(docRepo.findByTenderIdOrderByUploadedAtAsc(tenderId)).thenReturn(List.of(failedDoc));

        assertThat(assembler.assembleReport(tenderId).reportStatus()).isEqualTo(ReportStatus.FAILED);

        TenderDocumentEntity okDoc = doc(completedTender, "clean.pdf", DocumentRole.DATA_SHEET, (short) 3,
                IngestionStatus.PROCESSED, DocumentProcessingStatus.PROCESSED, 2);
        when(docRepo.findByTenderIdOrderByUploadedAtAsc(tenderId)).thenReturn(List.of(okDoc));
        assertThat(assembler.assembleReport(tenderId).reportStatus()).isEqualTo(ReportStatus.COMPLETE);

        // Verify mutually exclusive document summary counting when unsupported/failed/duplicate/pending/processing docs coexist
        TenderDocumentEntity unsupportedPendingState = doc(completedTender, "bad.exe", DocumentRole.UNKNOWN, null,
                IngestionStatus.UNSUPPORTED, DocumentProcessingStatus.PENDING, null);
        TenderDocumentEntity duplicateSkipped = doc(completedTender, "dup.pdf", DocumentRole.UNKNOWN, null,
                IngestionStatus.DUPLICATE_SKIPPED, DocumentProcessingStatus.PENDING, null);
        TenderDocumentEntity pendingDoc = doc(completedTender, "queued.pdf", DocumentRole.UNKNOWN, null,
                IngestionStatus.INGESTED, DocumentProcessingStatus.PENDING, null);
        TenderDocumentEntity processingDoc = doc(completedTender, "running.pdf", DocumentRole.UNKNOWN, null,
                IngestionStatus.INGESTED, DocumentProcessingStatus.PROCESSING, null);

        when(docRepo.findByTenderIdOrderByUploadedAtAsc(tenderId))
                .thenReturn(List.of(okDoc, unsupportedPendingState, duplicateSkipped, pendingDoc, processingDoc));
        TenderReport mixedReport = assembler.assembleReport(tenderId);
        assertThat(mixedReport.reportStatus()).isEqualTo(ReportStatus.PROCESSING);
        assertThat(mixedReport.documentInventory()).hasSize(5);
        assertThat(mixedReport.extractionSummary().totalUploadedDocuments()).isEqualTo(5);
        assertThat(mixedReport.extractionSummary().processedDocuments()).isEqualTo(1);
        assertThat(mixedReport.extractionSummary().failedDocuments()).isEqualTo(1);
        assertThat(mixedReport.extractionSummary().pendingDocuments()).isEqualTo(2);
        assertThat(mixedReport.documentInventory().get(2).extractionStatus()).isEqualTo("DUPLICATE_SKIPPED");
    }

    private TenderDocumentEntity doc(
            TenderEntity tender, String name, DocumentRole role, Short rank,
            IngestionStatus ing, DocumentProcessingStatus proc, Integer pages) {
        TenderDocumentEntity d = new TenderDocumentEntity(
                UUID.randomUUID(), tender, name, "pdf", "application/pdf", 1024L,
                UUID.randomUUID().toString(), null, "secret-dir/internal/" + name,
                role, rank, ing, null, Instant.now());
        // Simulate persisted processingStatus via reflection for unit test without DB write
        org.springframework.test.util.ReflectionTestUtils.setField(d, "processingStatus", proc);
        org.springframework.test.util.ReflectionTestUtils.setField(d, "pageCount", pages);
        return d;
    }

    private SourceReferenceEntity ref(
            TenderEntity tender, TenderDocumentEntity doc, SourceType type, Integer page, String sheet, String excerpt) {
        return new SourceReferenceEntity(UUID.randomUUID(), tender, doc, type, page, "Section",
                null, null, null, null, sheet, null, excerpt, BigDecimal.ONE);
    }

    private ExtractedValueEntity val(
            TenderEntity tender, SourceReferenceEntity sr, ExtractedValueTargetType type, UUID targetId,
            String raw, String norm, ResolutionState state, Short rank, UUID supersedes) {
        return new ExtractedValueEntity(UUID.randomUUID(), tender, sr, type, targetId, raw, norm,
                null, null, null, ExtractionValueStatus.EXTRACTED, rank, state, supersedes,
                BigDecimal.ONE, raw, null);
    }
}

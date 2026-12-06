package com.analyzertensor.tis.corrigendum;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.analyzertensor.tis.classification.PrecedenceRankResolver;
import com.analyzertensor.tis.common.enums.AmendmentAction;
import com.analyzertensor.tis.common.enums.AmendmentAssociationStatus;
import com.analyzertensor.tis.common.enums.CorrigendumType;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.ParameterGroup;
import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.common.enums.ResolutionDecisionStatus;
import com.analyzertensor.tis.common.enums.ResolutionRule;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.corrigendum.AmendmentAssociationService.AmendmentDraft;
import com.analyzertensor.tis.corrigendum.PrecedenceResolutionService.ResolutionOutcome;
import com.analyzertensor.tis.extraction.pump.ParameterAliasRegistry;
import com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionService;
import com.analyzertensor.tis.normalization.UnitNormalizationService;
import com.analyzertensor.tis.persistence.entity.AmendmentItemEntity;
import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.entity.ResolutionDecisionEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PrecedenceResolutionServiceTest {

    private final PrecedenceResolutionService resolutionService = new PrecedenceResolutionService(
            new PrecedenceRankResolver(),
            new UnitNormalizationService(),
            new PumpQuantityExtractionService(),
            new ParameterAliasRegistry(),
            new ObjectMapper()
    );

    @Test
    void dataSheetBeatsBoqEvenWhenBoqIsUploadedLater() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity dataSheet = sampleDoc(tender, "Pump_DataSheet.pdf", DocumentRole.DATA_SHEET, (short) 3,
                Instant.parse("2026-01-01T10:00:00Z"));
        TenderDocumentEntity boq = sampleDoc(tender, "Pump_BOQ_Revised_Price.xlsx", DocumentRole.BOQ, (short) 6,
                Instant.parse("2026-01-15T10:00:00Z"));

        PumpRequirementEntity pump = samplePump(tender, dataSheet, "PMP-101", "Raw Water Pump");
        PumpParameterEntity headParam = sampleParam(pump, ParameterGroup.HYDRAULIC, "total_head", "Total Head");

        ExtractedValueEntity dsVal = sampleValue(tender, dataSheet, ExtractedValueTargetType.PUMP_PARAMETER,
                headParam.getId(), "45 m", "45", "45", "m", (short) 3);
        ExtractedValueEntity boqVal = sampleValue(tender, boq, ExtractedValueTargetType.PUMP_PARAMETER,
                headParam.getId(), "35 m", "35", "35", "m", (short) 6);

        ResolutionOutcome outcome = resolutionService.resolve(
                tender, List.of(pump), List.of(headParam), List.of(dsVal, boqVal), List.of());

        assertThat(dsVal.getResolutionState()).isEqualTo(ResolutionState.EFFECTIVE);
        assertThat(boqVal.getResolutionState()).isEqualTo(ResolutionState.SUPERSEDED);
        assertThat(headParam.getEffectiveValueId()).isEqualTo(dsVal.getId());
        assertThat(outcome.decisions()).hasSize(1);
        assertThat(outcome.decisions().get(0).getRuleApplied()).isEqualTo(ResolutionRule.PRECEDENCE_HIERARCHY);
        assertThat(outcome.decisions().get(0).getSelectedEffectiveValueId()).isEqualTo(dsVal.getId());
    }

    @Test
    void newerEqualPrecedenceDocumentWithoutSupersessionProducesConflictAndDoesNotOverwrite() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity spec1 = sampleDoc(tender, "Tech_Spec_Vol1.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4,
                Instant.parse("2026-01-01T10:00:00Z"));
        TenderDocumentEntity spec2 = sampleDoc(tender, "Tech_Spec_Vol2.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4,
                Instant.parse("2026-01-20T10:00:00Z"));

        PumpRequirementEntity pump = samplePump(tender, spec1, "PMP-101", "Raw Water Pump");
        PumpParameterEntity powerParam = sampleParam(pump, ParameterGroup.ELECTRICAL, "motor_power", "Motor Power");

        ExtractedValueEntity v1 = sampleValue(tender, spec1, ExtractedValueTargetType.PUMP_PARAMETER,
                powerParam.getId(), "45 kW", "45", "45", "kW", (short) 4);
        ExtractedValueEntity v2 = sampleValue(tender, spec2, ExtractedValueTargetType.PUMP_PARAMETER,
                powerParam.getId(), "55 kW", "55", "55", "kW", (short) 4);

        ResolutionOutcome outcome = resolutionService.resolve(
                tender, List.of(pump), List.of(powerParam), List.of(v1, v2), List.of());

        assertThat(v1.getResolutionState()).isEqualTo(ResolutionState.CONFLICTING);
        assertThat(v2.getResolutionState()).isEqualTo(ResolutionState.CONFLICTING);
        assertThat(powerParam.getEffectiveValueId()).isNull();
        assertThat(powerParam.getExtractionStatus()).isEqualTo(ExtractionValueStatus.CONFLICTING);
        assertThat(outcome.decisions().get(0).getResolutionStatus()).isEqualTo(ResolutionDecisionStatus.CONFLICTING);
        assertThat(outcome.decisions().get(0).getRuleApplied()).isEqualTo(ResolutionRule.UNSPECIFIED_NEWER_DOC_CONFLICT);
        assertThat(outcome.warnings()).extracting(CorrigendumIdentificationService.PendingResolutionWarning::warningType)
                .contains(WarningType.EQUAL_PRECEDENCE_CONFLICT);
    }

    @Test
    void chronologicalCorrigendumChainPreservesAllHistoryAndLeavesSiblingPumpUntouched() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity spec = sampleDoc(tender, "Tech_Spec.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4,
                Instant.parse("2026-01-01T10:00:00Z"));
        TenderDocumentEntity corrDoc1 = sampleDoc(tender, "Corrigendum_1.pdf", DocumentRole.CORRIGENDUM, (short) 1,
                Instant.parse("2026-01-10T10:00:00Z"));
        TenderDocumentEntity corrDoc2 = sampleDoc(tender, "Corrigendum_2.pdf", DocumentRole.CORRIGENDUM, (short) 1,
                Instant.parse("2026-01-20T10:00:00Z"));

        CorrigendumEntity c1 = new CorrigendumEntity(UUID.randomUUID(), tender, corrDoc1, CorrigendumType.CORRIGENDUM,
                "1", LocalDate.of(2026, 1, 10), 1, "Corrigendum 1", BigDecimal.ONE, "test", null);
        CorrigendumEntity c2 = new CorrigendumEntity(UUID.randomUUID(), tender, corrDoc2, CorrigendumType.CORRIGENDUM,
                "2", LocalDate.of(2026, 1, 20), 2, "Corrigendum 2", BigDecimal.ONE, "test", null);

        PumpRequirementEntity pump1 = samplePump(tender, spec, "PMP-101", "Raw Water Pump");
        PumpRequirementEntity pump2 = samplePump(tender, spec, "PMP-102", "Clear Water Pump");

        PumpParameterEntity p1Flow = sampleParam(pump1, ParameterGroup.HYDRAULIC, "flow_rate", "Flow Rate");
        PumpParameterEntity p2Flow = sampleParam(pump2, ParameterGroup.HYDRAULIC, "flow_rate", "Flow Rate");

        ExtractedValueEntity p1Orig = sampleValue(tender, spec, ExtractedValueTargetType.PUMP_PARAMETER,
                p1Flow.getId(), "100 m3/h", "100", "100", "m3/h", (short) 4);
        ExtractedValueEntity p2Orig = sampleValue(tender, spec, ExtractedValueTargetType.PUMP_PARAMETER,
                p2Flow.getId(), "80 m3/h", "80", "80", "m3/h", (short) 4);

        AmendmentDraft a1 = new AmendmentDraft(new AmendmentItemEntity(
                UUID.randomUUID(), tender, c1, sampleRef(tender, corrDoc1, "PMP-101 Flow Rate 125 m3/h"),
                AmendmentAction.MODIFIES_PARAMETER, ExtractedValueTargetType.PUMP_PARAMETER, p1Flow.getId(),
                "PMP-101", "Raw Water Pump", "flow_rate", null, "For 100 m3/h read 125 m3/h",
                "125 m3/h", "125", "m3/h", null, AmendmentAssociationStatus.MATCHED, BigDecimal.ONE, "matched", null
        ), "100 m3/h");

        AmendmentDraft a2 = new AmendmentDraft(new AmendmentItemEntity(
                UUID.randomUUID(), tender, c2, sampleRef(tender, corrDoc2, "PMP-101 Flow Rate 150 m3/h"),
                AmendmentAction.MODIFIES_PARAMETER, ExtractedValueTargetType.PUMP_PARAMETER, p1Flow.getId(),
                "PMP-101", "Raw Water Pump", "flow_rate", null, "For 125 m3/h read 150 m3/h",
                "150 m3/h", "150", "m3/h", null, AmendmentAssociationStatus.MATCHED, BigDecimal.ONE, "matched", null
        ), "125 m3/h");

        ResolutionOutcome outcome = resolutionService.resolve(
                tender,
                List.of(pump1, pump2),
                List.of(p1Flow, p2Flow),
                List.of(p1Orig, p2Orig),
                List.of(a1, a2)
        );

        assertThat(outcome.newlyCreatedValues()).hasSize(2);
        ExtractedValueEntity c1Val = outcome.newlyCreatedValues().get(0);
        ExtractedValueEntity c2Val = outcome.newlyCreatedValues().get(1);

        assertThat(p1Orig.getResolutionState()).isEqualTo(ResolutionState.SUPERSEDED);
        assertThat(c1Val.getResolutionState()).isEqualTo(ResolutionState.SUPERSEDED);
        assertThat(c1Val.getSupersedesValueId()).isEqualTo(p1Orig.getId());
        assertThat(c2Val.getResolutionState()).isEqualTo(ResolutionState.EFFECTIVE);
        assertThat(c2Val.getSupersedesValueId()).isEqualTo(c1Val.getId());
        assertThat(p1Flow.getEffectiveValueId()).isEqualTo(c2Val.getId());

        // Untouched sibling pump retains its original value as EFFECTIVE.
        assertThat(p2Orig.getResolutionState()).isEqualTo(ResolutionState.EFFECTIVE);
        assertThat(p2Flow.getEffectiveValueId()).isEqualTo(p2Orig.getId());

        ResolutionDecisionEntity p1Decision = outcome.decisions().stream()
                .filter(d -> d.getTargetId().equals(p1Flow.getId()))
                .findFirst().orElseThrow();
        assertThat(p1Decision.getRuleApplied()).isEqualTo(ResolutionRule.CORRIGENDUM_SUPERSESSION);
        assertThat(p1Decision.getSelectedEffectiveValueId()).isEqualTo(c2Val.getId());
    }

    @Test
    void clarificationAddsContextWithoutOverwritingNumericValueAndWithdrawalPreservesHistory() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity spec = sampleDoc(tender, "Tech_Spec.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4,
                Instant.parse("2026-01-01T10:00:00Z"));
        TenderDocumentEntity clarDoc = sampleDoc(tender, "PreBid_Clarification.pdf", DocumentRole.CORRIGENDUM, (short) 1,
                Instant.parse("2026-01-12T10:00:00Z"));
        TenderDocumentEntity withdrawDoc = sampleDoc(tender, "Withdrawal_Notice.pdf", DocumentRole.CORRIGENDUM, (short) 1,
                Instant.parse("2026-01-18T10:00:00Z"));

        CorrigendumEntity clarCorr = new CorrigendumEntity(UUID.randomUUID(), tender, clarDoc, CorrigendumType.CLARIFICATION,
                "1", LocalDate.of(2026, 1, 12), 1, "Pre-Bid Clarification 1", BigDecimal.ONE, "test", null);
        CorrigendumEntity wCorr = new CorrigendumEntity(UUID.randomUUID(), tender, withdrawDoc, CorrigendumType.WITHDRAWAL_NOTICE,
                "2", LocalDate.of(2026, 1, 18), 2, "Withdrawal Notice", BigDecimal.ONE, "test", null);

        PumpRequirementEntity mainPump = samplePump(tender, spec, "PMP-101", "Main Pump");
        PumpParameterEntity headParam = sampleParam(mainPump, ParameterGroup.HYDRAULIC, "total_head", "Total Head");
        ExtractedValueEntity headOrig = sampleValue(tender, spec, ExtractedValueTargetType.PUMP_PARAMETER,
                headParam.getId(), "42 m", "42", "42", "m", (short) 4);

        PumpRequirementEntity standbyPump = samplePump(tender, spec, "PMP-901", "Standby Dosing Pump");
        PumpParameterEntity standbyFlow = sampleParam(standbyPump, ParameterGroup.HYDRAULIC, "flow_rate", "Flow Rate");
        ExtractedValueEntity standbyFlowOrig = sampleValue(tender, spec, ExtractedValueTargetType.PUMP_PARAMETER,
                standbyFlow.getId(), "12 m3/h", "12", "12", "m3/h", (short) 4);

        AmendmentDraft clarDraft = new AmendmentDraft(new AmendmentItemEntity(
                UUID.randomUUID(), tender, clarCorr, sampleRef(tender, clarDoc, "Clarification: 42 m head measured at flange"),
                AmendmentAction.CLARIFIES_REQUIREMENT, ExtractedValueTargetType.PUMP_PARAMETER, headParam.getId(),
                "PMP-101", "Main Pump", "total_head", null, "Clarification: head at flange",
                null, null, null, "Total head is measured at pump discharge flange",
                AmendmentAssociationStatus.MATCHED, BigDecimal.ONE, "matched", null
        ), null);

        AmendmentDraft withdrawDraft = new AmendmentDraft(new AmendmentItemEntity(
                UUID.randomUUID(), tender, wCorr, sampleRef(tender, withdrawDoc, "PMP-901 flow requirement deleted"),
                AmendmentAction.WITHDRAWS_REQUIREMENT, ExtractedValueTargetType.PUMP_PARAMETER, standbyFlow.getId(),
                "PMP-901", "Standby Dosing Pump", "flow_rate", null, "Standby Dosing Pump flow deleted",
                "WITHDRAWN", "WITHDRAWN", null, null,
                AmendmentAssociationStatus.MATCHED, BigDecimal.ONE, "matched", null
        ), null);

        ResolutionOutcome outcome = resolutionService.resolve(
                tender,
                List.of(mainPump, standbyPump),
                List.of(headParam, standbyFlow),
                List.of(headOrig, standbyFlowOrig),
                List.of(clarDraft, withdrawDraft)
        );

        // Clarification preserves numeric value 42 m and attaches notes.
        assertThat(headOrig.getResolutionState()).isEqualTo(ResolutionState.EFFECTIVE);
        assertThat(headOrig.getNormalizedValue()).isEqualTo("42");
        assertThat(headOrig.getInterpretationNotes()).contains("discharge flange");
        ResolutionDecisionEntity clarDecision = outcome.decisions().stream()
                .filter(d -> d.getTargetId().equals(headParam.getId()))
                .findFirst().orElseThrow();
        assertThat(clarDecision.getResolutionStatus()).isEqualTo(ResolutionDecisionStatus.CLARIFIED);
        assertThat(clarDecision.getRuleApplied()).isEqualTo(ResolutionRule.CLARIFICATION_CONTEXT);

        // Withdrawal retains original extracted evidence as SUPERSEDED and marks withdrawal explicitly.
        assertThat(standbyFlowOrig.getResolutionState()).isEqualTo(ResolutionState.SUPERSEDED);
        ResolutionDecisionEntity withdrawDecision = outcome.decisions().stream()
                .filter(d -> d.getTargetId().equals(standbyFlow.getId()))
                .findFirst().orElseThrow();
        assertThat(withdrawDecision.getResolutionStatus()).isEqualTo(ResolutionDecisionStatus.WITHDRAWN);
        assertThat(withdrawDecision.getRuleApplied()).isEqualTo(ResolutionRule.EXPLICIT_WITHDRAWAL);
        assertThat(outcome.warnings()).extracting(CorrigendumIdentificationService.PendingResolutionWarning::warningType)
                .contains(WarningType.WITHDRAWN_REQUIREMENT);
    }

    @Test
    void detectsSupersessionCycleAndGuardsInvalidWithdrawnTransition() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity spec = sampleDoc(tender, "Tech_Spec.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4,
                Instant.now());
        PumpRequirementEntity pump = samplePump(tender, spec, "PMP-101", "Main Pump");
        PumpParameterEntity param = sampleParam(pump, ParameterGroup.HYDRAULIC, "flow_rate", "Flow Rate");

        ExtractedValueEntity v1 = sampleValue(tender, spec, ExtractedValueTargetType.PUMP_PARAMETER,
                param.getId(), "100 m3/h", "100", "100", "m3/h", (short) 4);
        ExtractedValueEntity v2 = sampleValue(tender, spec, ExtractedValueTargetType.PUMP_PARAMETER,
                param.getId(), "120 m3/h", "120", "120", "m3/h", (short) 1);

        // Create cycle v1 -> v2 -> v1
        v1.setSupersedesValueId(v2.getId());
        v2.setSupersedesValueId(v1.getId());

        ResolutionOutcome outcome = resolutionService.resolve(
                tender, List.of(pump), List.of(param), List.of(v1, v2), List.of());

        assertThat(outcome.decisions().get(0).getRuleApplied()).isEqualTo(ResolutionRule.SUPERSESSION_CYCLE_BLOCKED);
        assertThat(outcome.decisions().get(0).getResolutionStatus()).isEqualTo(ResolutionDecisionStatus.CONFLICTING);
        assertThat(outcome.warnings()).extracting(CorrigendumIdentificationService.PendingResolutionWarning::warningType)
                .contains(WarningType.SUPERSESSION_CYCLE);

        assertThatThrownBy(() -> resolutionService.validateTransition(ResolutionState.WITHDRAWN, ResolutionState.EFFECTIVE))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("WITHDRAWN");
    }

    private TenderEntity sampleTender() {
        Instant now = Instant.now();
        return new TenderEntity(UUID.randomUUID(), "TND-RES-01", "Pump Plant", "Authority",
                TenderStatus.COMPLETED, now, now);
    }

    private TenderDocumentEntity sampleDoc(
            TenderEntity tender, String name, DocumentRole role, Short rank, Instant uploadedAt) {
        return new TenderDocumentEntity(UUID.randomUUID(), tender, name, "pdf", "application/pdf", 1000L,
                UUID.randomUUID().toString(), null, "storage/" + name, role, rank,
                IngestionStatus.PROCESSED, null, uploadedAt);
    }

    private SourceReferenceEntity sampleRef(TenderEntity tender, TenderDocumentEntity doc, String excerpt) {
        return new SourceReferenceEntity(UUID.randomUUID(), tender, doc, SourceType.PDF_TEXT, 1, "Section",
                null, null, null, null, null, null, excerpt, BigDecimal.ONE);
    }

    private PumpRequirementEntity samplePump(TenderEntity tender, TenderDocumentEntity doc, String tag, String name) {
        return new PumpRequirementEntity(UUID.randomUUID(), tender, tag, name, tag, PumpCategory.CENTRIFUGAL,
                "Horizontal", 2, ExtractionValueStatus.EXTRACTED, 1, 1, "1W + 1S", BigDecimal.ONE, "test", null,
                sampleRef(tender, doc, name));
    }

    private PumpParameterEntity sampleParam(PumpRequirementEntity pump, ParameterGroup group, String key, String label) {
        return new PumpParameterEntity(UUID.randomUUID(), pump, group, key, label, null, ExtractionValueStatus.EXTRACTED);
    }

    private ExtractedValueEntity sampleValue(
            TenderEntity tender,
            TenderDocumentEntity doc,
            ExtractedValueTargetType targetType,
            UUID targetId,
            String raw,
            String norm,
            String numStr,
            String unit,
            Short rank) {
        return new ExtractedValueEntity(
                UUID.randomUUID(),
                tender,
                sampleRef(tender, doc, raw),
                targetType,
                targetId,
                raw,
                norm,
                new BigDecimal(numStr),
                unit,
                unit,
                ExtractionValueStatus.EXTRACTED,
                rank,
                ResolutionState.ORIGINAL,
                null,
                new BigDecimal("0.9500"),
                raw,
                null
        );
    }
}

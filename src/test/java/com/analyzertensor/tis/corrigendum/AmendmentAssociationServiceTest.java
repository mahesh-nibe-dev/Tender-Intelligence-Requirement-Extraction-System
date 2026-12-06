package com.analyzertensor.tis.corrigendum;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.common.enums.AmendmentAction;
import com.analyzertensor.tis.common.enums.AmendmentAssociationStatus;
import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.CorrigendumType;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.ParameterGroup;
import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.corrigendum.AmendmentAssociationService.AssociationOutput;
import com.analyzertensor.tis.corrigendum.CorrigendumIdentificationService.CorrigendumRecord;
import com.analyzertensor.tis.extraction.pump.ParameterAliasRegistry;
import com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionService;
import com.analyzertensor.tis.normalization.UnitNormalizationService;
import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AmendmentAssociationServiceTest {

    private final AmendmentAssociationService associationService = new AmendmentAssociationService(
            new ParameterAliasRegistry(),
            new UnitNormalizationService(),
            new PumpQuantityExtractionService(),
            new ObjectMapper()
    );

    @Test
    void marksAmbiguousMultiplePumpReferenceInsteadOfGuessing() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity corrDoc = sampleDoc(tender, "Corrigendum_1.pdf");
        CorrigendumEntity corr = sampleCorrigendum(tender, corrDoc, CorrigendumType.CORRIGENDUM, "1", 1);

        PumpRequirementEntity pump1 = samplePump(tender, corrDoc, "PMP-101", "Raw Water Pump");
        PumpRequirementEntity pump2 = samplePump(tender, corrDoc, "PMP-102", "Clear Water Pump");
        PumpParameterEntity p1Flow = sampleParam(pump1, ParameterGroup.HYDRAULIC, "flow_rate", "Flow Rate");
        PumpParameterEntity p2Flow = sampleParam(pump2, ParameterGroup.HYDRAULIC, "flow_rate", "Flow Rate");

        // Generic phrase with no tag or pump name across 2 pumps -> MUST be AMBIGUOUS!
        ExtractedContentEntity seg = sampleSegment(tender, corrDoc,
                "Flow rate of pump shall be read as 200 m3/h.");

        AssociationOutput output = associationService.parseAndAssociate(
                tender,
                List.of(new CorrigendumRecord(corr, List.of(seg))),
                List.of(pump1, pump2),
                Map.of(pump1.getId(), List.of(p1Flow), pump2.getId(), List.of(p2Flow))
        );

        assertThat(output.amendmentDrafts()).hasSize(1);
        assertThat(output.amendmentDrafts().get(0).entity().getAssociationStatus())
                .isEqualTo(AmendmentAssociationStatus.AMBIGUOUS);
        assertThat(output.warnings())
                .extracting(CorrigendumIdentificationService.PendingResolutionWarning::warningType)
                .contains(WarningType.AMBIGUOUS_ASSOCIATION);
    }

    @Test
    void keepsUnrelatedCorrigendumUnmatchedWithoutAffectingPumps() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity corrDoc = sampleDoc(tender, "Corrigendum_Unrelated.pdf");
        CorrigendumEntity corr = sampleCorrigendum(tender, corrDoc, CorrigendumType.CORRIGENDUM, "3", 1);

        PumpRequirementEntity pump1 = samplePump(tender, corrDoc, "PMP-101", "Raw Water Pump");
        PumpParameterEntity p1Flow = sampleParam(pump1, ParameterGroup.HYDRAULIC, "flow_rate", "Flow Rate");

        ExtractedContentEntity seg = sampleSegment(tender, corrDoc,
                "Chiller Booster Pump (CBP-999) total head revised from 20 m to 35 m.");

        AssociationOutput output = associationService.parseAndAssociate(
                tender,
                List.of(new CorrigendumRecord(corr, List.of(seg))),
                List.of(pump1),
                Map.of(pump1.getId(), List.of(p1Flow))
        );

        assertThat(output.amendmentDrafts()).hasSize(1);
        assertThat(output.amendmentDrafts().get(0).entity().getAssociationStatus())
                .isEqualTo(AmendmentAssociationStatus.UNMATCHED);
        assertThat(output.warnings())
                .extracting(CorrigendumIdentificationService.PendingResolutionWarning::warningType)
                .contains(WarningType.UNMATCHED_CORRIGENDUM);
    }

    @Test
    void detectsIntraCorrigendumContradictionAndQuantityAndWithdrawalActions() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity corrDoc = sampleDoc(tender, "Corrigendum_2.pdf");
        CorrigendumEntity corr = sampleCorrigendum(tender, corrDoc, CorrigendumType.CORRIGENDUM, "2", 1);

        PumpRequirementEntity pump1 = samplePump(tender, corrDoc, "PMP-101", "Raw Water Pump");
        PumpParameterEntity p1Flow = sampleParam(pump1, ParameterGroup.HYDRAULIC, "flow_rate", "Flow Rate");

        ExtractedContentEntity seg1 = sampleSegment(tender, corrDoc,
                "For PMP-101, Flow Rate revised from 100 m3/h to 150 m3/h.");
        ExtractedContentEntity seg2 = sampleSegment(tender, corrDoc,
                "For PMP-101, Flow Rate shall be read as 180 m3/h.");
        ExtractedContentEntity seg3 = sampleSegment(tender, corrDoc,
                "Quantity of PMP-101 revised from 2 Nos to 3 Nos (2W + 1S).");

        AssociationOutput output = associationService.parseAndAssociate(
                tender,
                List.of(new CorrigendumRecord(corr, List.of(seg1, seg2, seg3))),
                List.of(pump1),
                Map.of(pump1.getId(), List.of(p1Flow))
        );

        assertThat(output.amendmentDrafts()).hasSize(3);
        assertThat(output.amendmentDrafts().get(0).entity().getAssociationStatus())
                .isEqualTo(AmendmentAssociationStatus.CONFLICTING);
        assertThat(output.amendmentDrafts().get(1).entity().getAssociationStatus())
                .isEqualTo(AmendmentAssociationStatus.CONFLICTING);
        assertThat(output.amendmentDrafts().get(2).entity().getTargetType())
                .isEqualTo(ExtractedValueTargetType.PUMP_QUANTITY);
        assertThat(output.amendmentDrafts().get(2).entity().getAmendmentAction())
                .isEqualTo(AmendmentAction.CHANGES_QUANTITY);
        assertThat(output.amendmentDrafts().get(2).entity().getRevisedNormalizedValue()).isEqualTo("3");
        assertThat(output.warnings())
                .extracting(CorrigendumIdentificationService.PendingResolutionWarning::warningType)
                .contains(WarningType.CONTRADICTORY_AMENDMENT);
    }

    private TenderEntity sampleTender() {
        Instant now = Instant.now();
        return new TenderEntity(UUID.randomUUID(), "TND-2026-02", "Lift Irrigation", "WRD",
                TenderStatus.COMPLETED, now, now);
    }

    private TenderDocumentEntity sampleDoc(TenderEntity tender, String filename) {
        return new TenderDocumentEntity(
                UUID.randomUUID(), tender, filename, "pdf", "application/pdf", 1024L,
                UUID.randomUUID().toString(), null, "storage/" + filename,
                DocumentRole.CORRIGENDUM, (short) 1, IngestionStatus.PROCESSED, null, Instant.now());
    }

    private CorrigendumEntity sampleCorrigendum(
            TenderEntity tender, TenderDocumentEntity doc, CorrigendumType type, String num, int seq) {
        return new CorrigendumEntity(UUID.randomUUID(), tender, doc, type, num,
                LocalDate.of(2026, 2, 1), seq, "Corrigendum " + num, new BigDecimal("0.9500"), "test", null);
    }

    private PumpRequirementEntity samplePump(TenderEntity tender, TenderDocumentEntity doc, String tag, String name) {
        SourceReferenceEntity sr = new SourceReferenceEntity(
                UUID.randomUUID(), tender, doc, SourceType.PDF_TEXT, 1, "Pump",
                null, null, null, null, null, null, name, new BigDecimal("0.9500"));
        return new PumpRequirementEntity(UUID.randomUUID(), tender, tag, name, tag, PumpCategory.CENTRIFUGAL,
                "Horizontal", 2, ExtractionValueStatus.EXTRACTED, 1, 1, "1W + 1S",
                new BigDecimal("0.9500"), "spec", null, sr);
    }

    private PumpParameterEntity sampleParam(PumpRequirementEntity pump, ParameterGroup group, String key, String label) {
        return new PumpParameterEntity(UUID.randomUUID(), pump, group, key, label, null, ExtractionValueStatus.EXTRACTED);
    }

    private ExtractedContentEntity sampleSegment(TenderEntity tender, TenderDocumentEntity doc, String text) {
        SourceReferenceEntity sr = new SourceReferenceEntity(
                UUID.randomUUID(), tender, doc, SourceType.PDF_TEXT, 1, "Body",
                null, null, null, null, null, null, text, new BigDecimal("0.9500"));
        return new ExtractedContentEntity(
                UUID.randomUUID(), tender, doc, sr, ContentKind.PARAGRAPH,
                ExtractionMethod.PDFBOX_TEXT, SegmentProcessingStatus.EXTRACTED, 1, text, null, false);
    }
}

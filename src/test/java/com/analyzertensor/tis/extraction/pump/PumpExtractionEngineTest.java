package com.analyzertensor.tis.extraction.pump;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.extraction.pump.PumpParameterExtractionService.ExtractionRunOutput;
import com.analyzertensor.tis.extraction.pump.PumpValidationService.ResolvedParameter;
import com.analyzertensor.tis.extraction.pump.PumpValidationService.ResolvedPump;
import com.analyzertensor.tis.extraction.pump.PumpValidationService.ValidatedPumpExtraction;
import com.analyzertensor.tis.normalization.UnitNormalizationService;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit tests covering varied extraction layouts, alias normalization, multi-section merging,
 * conflict preservation, ambiguity detection, and non-pump filtering.
 */
class PumpExtractionEngineTest {

    private PumpParameterExtractionService extractionService;
    private PumpValidationService validationService;
    private ObjectMapper objectMapper;
    private TenderEntity tender;
    private TenderDocumentEntity doc;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        extractionService = new PumpParameterExtractionService(
                new EquipmentClassifierService(),
                new PumpQuantityExtractionService(),
                new ParameterAliasRegistry(),
                new UnitNormalizationService(),
                objectMapper
        );
        validationService = new PumpValidationService();
        Instant now = Instant.now();
        tender = new TenderEntity(UUID.randomUUID(), "REF-1", "Test Tender", "Authority", TenderStatus.COMPLETED, now, now);
        doc = new TenderDocumentEntity(
                UUID.randomUUID(), tender, "spec.pdf", "pdf", "application/pdf", 1000L,
                "a".repeat(64), "a".repeat(64), "key", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4,
                IngestionStatus.PROCESSED, null, now);
    }

    @Test
    void extractsSinglePumpAndMultiplePumpsInScheduleFilteringNonPumps() throws Exception {
        List<List<String>> boqRows = List.of(
                List.of("Tag No", "Equipment Description", "Qty", "Rated Discharge", "TDH", "Motor Power"),
                List.of("P-101", "Process Transfer Centrifugal Pump", "2W + 1S", "100 L/s", "45 mwc", "75 HP"),
                List.of("V-201", "Butterfly Isolation Valve", "6 Nos.", "-", "-", "-"),
                List.of("CR-01", "EOT Crane in Pump House", "1 No.", "-", "-", "10 kW"),
                List.of("P-102", "Submersible Sludge Pump", "1 Duty + 1 Standby", "50 m3/h", "65.6 ft", "15 kW")
        );
        ExtractedContentEntity tableSeg = tableSegment(1, "Equipment Schedule", 1, boqRows);

        ValidatedPumpExtraction validated = run(List.of(tableSeg));

        assertThat(validated.pumps()).hasSize(2);

        ResolvedPump p1 = validated.pumps().get(0);
        assertThat(p1.pumpTag()).isEqualTo("P-101");
        assertThat(p1.quantity().totalQuantity()).isEqualTo(3);
        assertThat(p1.quantity().workingCount()).isEqualTo(2);
        assertThat(p1.quantity().standbyCount()).isEqualTo(1);
        assertParam(p1, "flow_rate", "100 L/s", "360 m3/h");
        assertParam(p1, "total_head", "45 mwc", "45 m");
        assertParam(p1, "motor_power", "75 HP", "55.9275 kW");

        ResolvedPump p2 = validated.pumps().get(1);
        assertThat(p2.pumpTag()).isEqualTo("P-102");
        assertThat(p2.quantity().totalQuantity()).isEqualTo(2);
        assertParam(p2, "flow_rate", "50 m3/h", "50 m3/h");
        assertParam(p2, "total_head", "65.6 ft", "19.9949 m");
    }

    @Test
    void extractsTransposedMultiPumpTableAndMergesMultiSectionSpecsWithConflicts() throws Exception {
        List<List<String>> transposed = List.of(
                List.of("Parameter", "Unit", "Primary Booster Pump (P-01)", "Backwash Pump (P-02)"),
                List.of("Capacity", "m3/h", "200", "400"),
                List.of("Total Dynamic Head", "m", "35", "20"),
                List.of("Impeller MOC", "-", "SS 316", "NOT STATED")
        );
        ExtractedContentEntity table = tableSegment(1, "Datasheets", 1, transposed);

        ExtractedContentEntity sec2Heading = textSegment(2, ContentKind.HEADING, "2.2 Pump Details",
                "Primary Booster Pump (P-01)");
        ExtractedContentEntity sec2Body = textSegment(3, ContentKind.PARAGRAPH, "2.2 Pump Details",
                "Quantity: 2 Nos.\nCapacity: 250 m3/h\nDriver Rating: 45 kW\nNoise Level: < 85 dBA");

        ValidatedPumpExtraction validated = run(List.of(table, sec2Heading, sec2Body));

        assertThat(validated.pumps()).hasSize(2);

        ResolvedPump p1 = validated.pumps().get(0);
        assertThat(p1.pumpTag()).isEqualTo("P-01");
        assertThat(p1.quantity().totalQuantity()).isEqualTo(2);
        assertThat(p1.quantity().workingCount()).isNull(); // Total != Duty assumption avoided

        ResolvedParameter conflictingFlow = p1.parameters().stream()
                .filter(p -> p.canonicalName().equals("flow_rate"))
                .findFirst()
                .orElseThrow();
        assertThat(conflictingFlow.status()).isEqualTo(ExtractionValueStatus.CONFLICTING);
        assertThat(conflictingFlow.values()).hasSize(2);
        assertThat(validated.warnings()).anyMatch(w -> w.warningType() == WarningType.CONFLICTING_SPECIFICATION);

        // Open-ended custom parameter captured dynamically
        assertThat(p1.parameters()).anyMatch(p -> p.canonicalName().equals("noise_level"));

        ResolvedPump p2 = validated.pumps().get(1);
        assertThat(p2.parameters()).anyMatch(p ->
                p.canonicalName().equals("impeller_material") && p.status() == ExtractionValueStatus.NOT_STATED);
    }

    @Test
    void flagsConflictingQuantitiesAmbiguousAssociationAndFalsePositives() throws Exception {
        ExtractedContentEntity falsePos = textSegment(1, ContentKind.PARAGRAPH, "Civil",
                "Pump room ventilation and lighting shall be completed prior to equipment delivery.");

        ExtractedContentEntity orphanTable = tableSegment(2, "Unclear Section", 1, List.of(
                List.of("Parameter", "Value"),
                List.of("Flow Rate", "150 m3/h"),
                List.of("Total Head", "30 m")
        ));

        ExtractedContentEntity conflictQtyPump = textSegment(3, ContentKind.PARAGRAPH, "Pump Unit",
                "Supply of 4 Nos. (2W + 1S) Vertical Turbine Pump (VTP-01) rated at 300 m3/h at 25 m head.");

        ValidatedPumpExtraction validated = run(List.of(falsePos, orphanTable, conflictQtyPump));

        assertThat(validated.pumps()).hasSize(1);
        ResolvedPump vtp = validated.pumps().get(0);
        assertThat(vtp.pumpTag()).isEqualTo("VTP-01");
        assertThat(vtp.quantity().status()).isEqualTo(ExtractionValueStatus.CONFLICTING);
        assertThat(validated.warnings()).anyMatch(w -> w.warningType() == WarningType.CONFLICTING_QUANTITY);
        assertThat(validated.warnings()).anyMatch(w -> w.warningType() == WarningType.AMBIGUOUS_ASSOCIATION);
    }

    private ValidatedPumpExtraction run(List<ExtractedContentEntity> segments) {
        ExtractionRunOutput raw = extractionService.extractFromContents(segments);
        return validationService.validateAndResolve(raw.drafts(), raw.warnings(), true);
    }

    private void assertParam(ResolvedPump pump, String canonicalName, String expectedRaw, String expectedNorm) {
        ResolvedParameter param = pump.parameters().stream()
                .filter(p -> p.canonicalName().equals(canonicalName))
                .findFirst()
                .orElseThrow();
        assertThat(param.values()).isNotEmpty();
        assertThat(param.values().get(0).rawValue()).isEqualTo(expectedRaw);
        assertThat(param.values().get(0).normalizedValue()).isEqualTo(expectedNorm);
    }

    private ExtractedContentEntity textSegment(int seq, ContentKind kind, String section, String text) {
        SourceReferenceEntity sr = new SourceReferenceEntity(
                UUID.randomUUID(), tender, doc, SourceType.PDF_TEXT, 1, section, null,
                null, null, null, null, null, text, new BigDecimal("0.9000"));
        return new ExtractedContentEntity(
                UUID.randomUUID(), tender, doc, sr, kind, ExtractionMethod.PDFBOX_TEXT,
                SegmentProcessingStatus.EXTRACTED, seq, text, null, false);
    }

    private ExtractedContentEntity tableSegment(int seq, String section, int page, List<List<String>> rows) throws Exception {
        StringBuilder flat = new StringBuilder();
        for (List<String> row : rows) {
            if (!flat.isEmpty()) {
                flat.append('\n');
            }
            flat.append(String.join(" | ", row));
        }
        String payload = objectMapper.writeValueAsString(Map.of("rows", new ArrayList<>(rows)));
        SourceReferenceEntity sr = new SourceReferenceEntity(
                UUID.randomUUID(), tender, doc, SourceType.PDF_TABLE, page, section, null,
                1, 1, 1, null, null, flat.toString(), new BigDecimal("0.9000"));
        return new ExtractedContentEntity(
                UUID.randomUUID(), tender, doc, sr, ContentKind.TABLE, ExtractionMethod.PDFBOX_TABLE,
                SegmentProcessingStatus.EXTRACTED, seq, flat.toString(), payload, false);
    }
}

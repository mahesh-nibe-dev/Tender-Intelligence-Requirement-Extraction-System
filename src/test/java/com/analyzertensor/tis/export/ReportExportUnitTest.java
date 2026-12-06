package com.analyzertensor.tis.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.analyzertensor.tis.api.report.TenderReportResponse;
import com.analyzertensor.tis.common.enums.AmendmentAction;
import com.analyzertensor.tis.common.enums.AmendmentAssociationStatus;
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
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.common.exception.ReportExportException;
import com.analyzertensor.tis.common.exception.UnsupportedExportFormatException;
import com.analyzertensor.tis.reporting.TenderReport;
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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;

class ReportExportUnitTest {

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final JsonReportExporter jsonExporter = new JsonReportExporter(objectMapper);
    private final PdfReportExporter pdfExporter = new PdfReportExporter();

    @Test
    void parsesExportFormatsAndSanitizesFilenamesSafely() {
        assertThat(ExportFormat.fromQueryParam("json")).isEqualTo(ExportFormat.JSON);
        assertThat(ExportFormat.fromQueryParam(" PDF ")).isEqualTo(ExportFormat.PDF);
        assertThat(ExportFormat.JSON.mediaType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(ExportFormat.PDF.mediaType()).isEqualTo(MediaType.APPLICATION_PDF);

        assertThatThrownBy(() -> ExportFormat.fromQueryParam("xml"))
                .isInstanceOf(UnsupportedExportFormatException.class);
        assertThatThrownBy(() -> ExportFormat.fromQueryParam(" "))
                .isInstanceOf(UnsupportedExportFormatException.class);
        assertThatThrownBy(() -> ExportFormat.fromQueryParam(null))
                .isInstanceOf(UnsupportedExportFormatException.class);

        UUID tenderId = UUID.randomUUID();
        TenderReport unsafeRefReport = minimalReport(tenderId, "../../etc/passwd\r\n\"<WT/2026:01>\"");
        String sanitizedName = ExportMetadata.buildSafeFilename(unsafeRefReport, ExportFormat.PDF);
        assertThat(sanitizedName).doesNotContain("..", "/", "\\", "\r", "\n", "\"", "<", ">");
        assertThat(sanitizedName).startsWith("tender-report-").endsWith(".pdf");

        TenderReport blankRefReport = minimalReport(tenderId, "   ../..   ");
        assertThat(ExportMetadata.buildSafeFilename(blankRefReport, ExportFormat.JSON))
                .isEqualTo("tender-report-" + tenderId + ".json");
    }

    @Test
    void jsonExporterMatchesCanonicalReportResponseStructureAndPreservesDecimalsAndTimestamps() throws Exception {
        TenderReport report = buildRichAuditReport();

        ByteArrayOutputStream exportOut = new ByteArrayOutputStream();
        jsonExporter.writeExport(report, exportOut);
        String exportedJson = exportOut.toString(StandardCharsets.UTF_8);

        String responseJson = objectMapper
                .copy()
                .configure(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false)
                .writeValueAsString(TenderReportResponse.from(report));

        JsonNode exportedTree = objectMapper.readTree(exportedJson);
        JsonNode responseTree = objectMapper.readTree(responseJson);

        assertThat(exportedTree).isEqualTo(responseTree);
        assertThat(exportedJson).contains("\"normalized_amount\" : 12500000.50");
        assertThat(exportedJson).contains("\"generated_at\" : \"2026-12-06T12:30:00Z\"");
        assertThat(exportedJson).doesNotContain("1.25000005E");
    }

    @Test
    void pdfExporterRendersMultiPageReadablePdfPreservingConflictsWithdrawnLongTextAndUnicode() throws Exception {
        TenderReport report = buildRichAuditReport();
        ByteArrayOutputStream pdfOut = new ByteArrayOutputStream();
        pdfExporter.writeExport(report, pdfOut);
        byte[] pdfBytes = pdfOut.toByteArray();

        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            int pages = doc.getNumberOfPages();
            assertThat(pages).isGreaterThanOrEqualTo(2);

            String text = new PDFTextStripper().getText(doc);

            // Title, status disclaimer, overview & timestamps
            assertThat(text).contains("TENDER INTELLIGENCE & REQUIREMENT EXTRACTION REPORT");
            assertThat(text).contains("REPORT STATUS: PARTIAL / REQUIRES REVIEW");
            assertThat(text).contains("WT/PUMP-2026/09");
            assertThat(text).contains("Municipal Water Utility");

            // Unicode and currency/engineering characters preserved cleanly without exception
            assertThat(text).contains("150 m");
            assertThat(text).contains("45°C");
            assertThat(text).contains("INR 1,50,000");

            // Effective vs superseded vs conflicting vs withdrawn semantics clearly marked
            assertThat(text).contains("150 m3/h");
            assertThat(text).contains("100 m3/h");
            assertThat(text).contains("SUPERSEDED");
            assertThat(text).contains("Conflicting Candidate Values Across Requirements");
            assertThat(text).contains("1450 rpm");
            assertThat(text).contains("2900 rpm");
            assertThat(text).contains("WITHDRAWN");
            assertThat(text.replaceAll("\\s+", " ")).contains("Excluded (WITHDRAWN)");

            // Compound AND/OR hierarchy
            assertThat(text).contains("[OR GROUP] COND-EXP");
            assertThat(text).contains("+-- COND-EXP-A");

            // Long multi-paragraph clause AND unbroken long token rendered from start to end without clipping!
            String compactText = text.replaceAll("\\s+", "");
            assertThat(text).contains("LONG-CLAUSE-START-MARKER");
            assertThat(compactText).contains("UNBROKEN_TOKEN_BOUNDARY_CHECK_" + "X".repeat(90));
            assertThat(text).contains("LONG-CLAUSE-END-MARKER");

            // Running page numbers present on pages
            assertThat(text).contains("Page 1 of " + pages);
            assertThat(text).contains("Page " + pages + " of " + pages);

            // Must never expose filesystem paths or storage keys
            assertThat(text).doesNotContain("secret-dir/internal");
        }
    }

    @Test
    void spillableBufferCleansUpTemporaryFilesAndWrapsStreamFailures() throws Exception {
        byte[] largePayload = ("LARGE-REPORT-CHUNK-").repeat(40_000).getBytes(StandardCharsets.UTF_8);
        assertThat(largePayload.length).isGreaterThan(512 * 1024);

        Resource resource;
        try (SpillableExportBuffer buffer = new SpillableExportBuffer(ExportFormat.JSON)) {
            buffer.outputStream().write(largePayload);
            resource = buffer.toResource();
            assertThat(buffer.size()).isEqualTo(largePayload.length);
        }

        // Verify exact payload read back cleanly and backing temp file deleted upon close()
        byte[] readBack;
        try (var in = resource.getInputStream()) {
            readBack = in.readAllBytes();
        }
        assertThat(readBack).isEqualTo(largePayload);
        // Temporary backing file is removed once its InputStream is closed.
        assertThatThrownBy(resource::getInputStream)
                .isInstanceOf(IOException.class);

        TenderReport emptyReport = minimalReport(UUID.randomUUID(), "REF-FAIL");
        OutputStream failingStream = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("Simulated broken pipe");
            }
        };
        assertThatThrownBy(() -> jsonExporter.writeExport(emptyReport, failingStream))
                .isInstanceOf(ReportExportException.class);
        assertThatThrownBy(() -> pdfExporter.writeExport(emptyReport, failingStream))
                .isInstanceOf(ReportExportException.class);
    }

    private TenderReport buildRichAuditReport() {
        UUID tenderId = UUID.randomUUID();
        UUID doc1Id = UUID.randomUUID();
        UUID doc2Id = UUID.randomUUID();
        Instant ts = Instant.parse("2026-12-06T12:30:00Z");

        TenderOverview overview = new TenderOverview(
                tenderId, "WT/PUMP-2026/09",
                "Réhabilitation Station Pompage ≥ 150 m³/h",
                "Municipal Water Utility",
                TenderStatus.COMPLETED_WITH_WARNINGS,
                "COMPLETED_WITH_WARNINGS",
                List.of("2026-12-01"),
                "2026-12-28T17:00+05:30",
                "2026-12-29T11:00+05:30",
                null,
                "2026-12-10T11:00+05:30",
                "2026-12-15T17:00+05:30",
                ts, ts, ts
        );

        ReportSourceCoordinates src1Coords = new ReportSourceCoordinates(
                UUID.randomUUID(), SourceType.PDF_TEXT, 4, null, "4.2 Hydraulic Specs",
                0, 2, null, null, new BigDecimal("0.96"),
                "Débit nominal ≥ 150 m³/h ± 5% @ 45°C — €25,000 / ₹1,50,000");
        ReportSourceSummary src1 = new ReportSourceSummary(doc1Id, "Specs.pdf", src1Coords);

        ReportSourceCoordinates src2Coords = new ReportSourceCoordinates(
                UUID.randomUUID(), SourceType.EXCEL_CELL, null, "Sheet_BoQ", "Pump Data",
                null, 5, 2, "C6", new BigDecimal("0.91"), "Speed 1450 rpm vs 2900 rpm");
        ReportSourceSummary src2 = new ReportSourceSummary(doc2Id, "Corrigendum_1.xlsx", src2Coords);

        UUID flowHistId = UUID.randomUUID();
        UUID flowEffId = UUID.randomUUID();
        ReportValue flowHist = new ReportValue(
                flowHistId, "100 m3/h", "100 m3/h", new BigDecimal("100.00"), "m3/h", "m3/h",
                ExtractionValueStatus.EXTRACTED, ResolutionState.SUPERSEDED, (short) 4, null, null,
                new BigDecimal("0.92"), "Flow 100 m3/h", null, doc1Id, "Specs.pdf", src1Coords);
        ReportValue flowEff = new ReportValue(
                flowEffId, "150 m3/h", "150 m3/h", new BigDecimal("150.00"), "m3/h", "m3/h",
                ExtractionValueStatus.EXTRACTED, ResolutionState.EFFECTIVE, (short) 1, UUID.randomUUID(), flowHistId,
                new BigDecimal("0.98"), "Flow revised to 150 m3/h", "Corrigendum supersedes spec",
                doc2Id, "Corrigendum_1.xlsx", src2Coords);

        ReportValue conf1 = new ReportValue(
                UUID.randomUUID(), "1450 rpm", "1450 rpm", new BigDecimal("1450"), "rpm", "rpm",
                ExtractionValueStatus.EXTRACTED, ResolutionState.CONFLICTING, (short) 3, null, null,
                new BigDecimal("0.88"), "Speed 1450 rpm", null, doc1Id, "Specs.pdf", src1Coords);
        ReportValue conf2 = new ReportValue(
                UUID.randomUUID(), "2900 rpm", "2900 rpm", new BigDecimal("2900"), "rpm", "rpm",
                ExtractionValueStatus.EXTRACTED, ResolutionState.CONFLICTING, (short) 3, null, null,
                new BigDecimal("0.88"), "Speed 2900 rpm", null, doc2Id, "Corrigendum_1.xlsx", src2Coords);

        ReportPump pump1 = new ReportPump(
                UUID.randomUUID(), "PUMP-001", "Raw Water Centrifugal Pump", "PMP-101",
                PumpCategory.CENTRIFUGAL, "Horizontal Split Case", true, "ACTIVE",
                new BigDecimal("0.97"), "Matched pump schedule",
                new ReportQuantity(3, 2, 1, ExtractionValueStatus.EXTRACTED, "EFFECTIVE", "2W + 1S",
                        flowEff, List.of(), List.of()),
                List.of(
                        new ReportPumpParameter(UUID.randomUUID(), ParameterGroup.HYDRAULIC, "flow_rate", "Flow Rate",
                                ExtractionValueStatus.EXTRACTED, ResolutionState.EFFECTIVE, false,
                                flowEff, List.of(), List.of(flowHist), src2),
                        new ReportPumpParameter(UUID.randomUUID(), ParameterGroup.MECHANICAL, "speed", "Speed",
                                ExtractionValueStatus.EXTRACTED, ResolutionState.CONFLICTING, false,
                                null, List.of(conf1, conf2), List.of(), src1),
                        new ReportPumpParameter(UUID.randomUUID(), ParameterGroup.ELECTRICAL, "heater_rating", "Space Heater",
                                ExtractionValueStatus.EXTRACTED, ResolutionState.WITHDRAWN, true,
                                null, List.of(), List.of(flowHist), src1)
                ),
                List.of("Dual mechanical seal compliant with API 682"),
                src1
        );

        String longDescription = "LONG-CLAUSE-START-MARKER "
                + "All bidders must provide audited balance sheets, profit-and-loss statements, net worth certificates, "
                + "and bank solvency confirmations spanning three consecutive financial years with uninterrupted manufacturing track record. "
                + ("Additional detailed compliance obligation across multi-page technical and commercial evaluation sections. ").repeat(18)
                + "UNBROKEN_TOKEN_BOUNDARY_CHECK_" + "X".repeat(90) + " "
                + "LONG-CLAUSE-END-MARKER";

        ReportBidCondition childA = new ReportBidCondition(
                UUID.randomUUID(), "COND-EXP-A", UUID.randomUUID(), BidConditionCategory.EXPERIENCE,
                "SIMILAR_WORK", "Single Similar Work >= INR 1.25 Cr", longDescription,
                "One completed work of INR 12,500,000.50", RequirementLevel.MANDATORY,
                BidderApplicability.MANUFACTURER, null, 1, ComparisonOperator.GTE,
                ">= 12,500,000.50", new BigDecimal("12500000.50"), "INR", new BigDecimal("12500000.50"),
                null, null, null, 1, "2021-2024", null, null, null, null, "MSE exemption applicable",
                "Clause 3.1(a)", BidConditionStatus.EXTRACTED, false, new BigDecimal("0.94"), null,
                null, List.of(), List.of(), List.of(), src1
        );
        ReportBidCondition parentOr = new ReportBidCondition(
                UUID.randomUUID(), "COND-EXP", null, BidConditionCategory.EXPERIENCE,
                "COMPOUND", "Experience Alternative Paths", "Either option A or option B",
                "Compound OR criteria", RequirementLevel.MANDATORY, BidderApplicability.ALL_BIDDERS,
                LogicalOperator.OR, 0, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, "Clause 3.1",
                BidConditionStatus.EXTRACTED, false, new BigDecimal("0.95"), null,
                null, List.of(), List.of(), List.of(childA), src1
        );
        ReportBidCondition withdrawnEmd = new ReportBidCondition(
                UUID.randomUUID(), "COND-EMD-OLD", null, BidConditionCategory.EMD,
                "DEPOSIT", "Withdrawn Fee Condition", "Fee waived", "Withdrawn",
                RequirementLevel.MANDATORY, BidderApplicability.ALL_BIDDERS, null, 0, null, null,
                new BigDecimal("500000"), "INR", new BigDecimal("500000"), null, null, null, null,
                null, null, null, null, null, null, "Clause 1.9",
                BidConditionStatus.WITHDRAWN, true, new BigDecimal("0.90"), null,
                null, List.of(), List.of(), List.of(), src1
        );

        Map<BidConditionCategory, List<ReportBidCondition>> byCat = new EnumMap<>(BidConditionCategory.class);
        byCat.put(BidConditionCategory.EXPERIENCE, List.of(parentOr));
        byCat.put(BidConditionCategory.EMD, List.of(withdrawnEmd));

        ReportResolutionDecision conflictDecision = new ReportResolutionDecision(
                UUID.randomUUID(), ExtractedValueTargetType.PUMP_PARAMETER, UUID.randomUUID(),
                "PMP-101 :: speed", ResolutionDecisionStatus.CONFLICTING, ResolutionRule.EQUAL_PRECEDENCE_CONFLICT,
                null, null, List.of(conf1.valueId(), conf2.valueId()),
                "Rank 3 vs Rank 3", "NO_AMENDMENT", "Equal-precedence contradiction on speed",
                "Manual engineering review required", ts
        );

        return new TenderReport(
                "1.0",
                ReportStatus.PARTIAL,
                ts,
                overview,
                List.of(
                        new DocumentInventoryItem(doc1Id, "Specs.pdf", "pdf", "application/pdf", 2048L,
                                DocumentRole.TECHNICAL_SPECIFICATION, (short) 4, null,
                                IngestionStatus.PROCESSED, DocumentProcessingStatus.PROCESSED, "EXTRACTED",
                                8, null, 12, false, null, null, List.of(), ts, ts),
                        new DocumentInventoryItem(doc2Id, "Corrigendum_1.xlsx", "xlsx",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", 1024L,
                                DocumentRole.CORRIGENDUM, (short) 1, 1,
                                IngestionStatus.PROCESSED, DocumentProcessingStatus.PROCESSED, "EXTRACTED",
                                null, 2, 6, false, null, null, List.of(), ts, ts)
                ),
                List.of(pump1),
                new ReportBidConditionsSection(3, byCat, List.of(
                        new ReportDocumentRequirement(UUID.randomUUID(), "DOC-01", parentOr.conditionId(),
                                "Audited Financial Statements", "Turnover proof", RequirementLevel.MANDATORY,
                                BidderApplicability.ALL_BIDDERS, "Experience", "Statutory Auditor", "Technical Bid",
                                "Clause 4.1", "Submit 3 years audited accounts", BidConditionStatus.EXTRACTED,
                                new BigDecimal("0.93"), null, src1)
                )),
                new CorrigendumHistory(
                        List.of(new ReportCorrigendum(UUID.randomUUID(), doc2Id, "Corrigendum_1.xlsx",
                                CorrigendumType.CORRIGENDUM, "CORR-01", LocalDate.of(2026, 12, 4), 1,
                                "Corrigendum No. 1", new BigDecimal("0.96"), "Title cue", src2Coords)),
                        List.of(new ReportAmendment(UUID.randomUUID(), UUID.randomUUID(), AmendmentAction.MODIFIES_PARAMETER,
                                ExtractedValueTargetType.PUMP_PARAMETER, pump1.pumpId(), "PMP-101", "Raw Water Pump",
                                "flow_rate", "4.2", "Flow revised to 150 m3/h", "150 m3/h", "150 m3/h", "m3/h",
                                null, AmendmentAssociationStatus.MATCHED,
                                new BigDecimal("0.95"), "Matched", flowEffId, src2Coords)),
                        List.of(conflictDecision),
                        List.of(conflictDecision)
                ),
                List.of(new ReportWarning(UUID.randomUUID(), WarningSeverity.CRITICAL, WarningType.CONFLICTING_SPECIFICATION,
                        ExtractedValueTargetType.PUMP_PARAMETER, pump1.pumpId(),
                        "Speed values 1450 rpm and 2900 rpm conflict at equal precedence", "OPEN", src1, src2)),
                new ExtractionSummary(2, 2, 0, 0, 1, 1, 0, 3, 3, 1, 1, 1, 1, 1, 1, 1)
        );
    }

    private TenderReport minimalReport(UUID tenderId, String refNo) {
        Instant ts = Instant.parse("2026-12-06T12:30:00Z");
        return new TenderReport(
                "1.0", ReportStatus.PARTIAL, ts,
                new TenderOverview(tenderId, refNo, "Empty Tender", null,
                        TenderStatus.CREATED, "UPLOADED", List.of(), null, null, null, null, null, ts, ts, null),
                List.of(), List.of(),
                new ReportBidConditionsSection(0, Map.of(), List.of()),
                new CorrigendumHistory(List.of(), List.of(), List.of(), List.of()),
                List.of(),
                new ExtractionSummary(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        );
    }
}

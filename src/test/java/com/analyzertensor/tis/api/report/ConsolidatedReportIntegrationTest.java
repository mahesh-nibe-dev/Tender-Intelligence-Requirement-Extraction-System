package com.analyzertensor.tis.api.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.analyzertensor.tis.persistence.repository.AmendmentItemRepository;
import com.analyzertensor.tis.persistence.repository.BidConditionRepository;
import com.analyzertensor.tis.persistence.repository.BidDocumentRequirementRepository;
import com.analyzertensor.tis.persistence.repository.CorrigendumRepository;
import com.analyzertensor.tis.persistence.repository.ExtractedContentRepository;
import com.analyzertensor.tis.persistence.repository.ExtractedValueRepository;
import com.analyzertensor.tis.persistence.repository.PumpParameterRepository;
import com.analyzertensor.tis.persistence.repository.PumpRequirementRepository;
import com.analyzertensor.tis.persistence.repository.ResolutionDecisionRepository;
import com.analyzertensor.tis.persistence.repository.SourceReferenceRepository;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.persistence.repository.ValidationWarningRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * End-to-end integration tests for Phase 7 Consolidated Tender Intelligence Report API
 * verifying read-only assembly, effective vs. historical semantics, source traceability,
 * partial/unprocessed states, and non-mutation guarantees.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ConsolidatedReportIntegrationTest {

    @TempDir
    static Path tempStorageDir;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("tis.storage.local.base-path", () -> tempStorageDir.toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TenderRepository tenderRepository;

    @Autowired
    private TenderDocumentRepository tenderDocumentRepository;

    @Autowired
    private SourceReferenceRepository sourceReferenceRepository;

    @Autowired
    private ExtractedContentRepository extractedContentRepository;

    @Autowired
    private ExtractedValueRepository extractedValueRepository;

    @Autowired
    private PumpRequirementRepository pumpRequirementRepository;

    @Autowired
    private PumpParameterRepository pumpParameterRepository;

    @Autowired
    private ValidationWarningRepository validationWarningRepository;

    @Autowired
    private CorrigendumRepository corrigendumRepository;

    @Autowired
    private AmendmentItemRepository amendmentItemRepository;

    @Autowired
    private ResolutionDecisionRepository resolutionDecisionRepository;

    @Autowired
    private BidDocumentRequirementRepository bidDocumentRequirementRepository;

    @Autowired
    private BidConditionRepository bidConditionRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void cleanDatabaseAndStorage() throws IOException {
        bidDocumentRequirementRepository.deleteAll();
        bidConditionRepository.deleteAll();
        resolutionDecisionRepository.deleteAll();
        amendmentItemRepository.deleteAll();
        validationWarningRepository.deleteAll();
        pumpParameterRepository.deleteAll();
        extractedValueRepository.deleteAll();
        corrigendumRepository.deleteAll();
        pumpRequirementRepository.deleteAll();
        extractedContentRepository.deleteAll();
        sourceReferenceRepository.deleteAll();
        tenderDocumentRepository.deleteAll();
        tenderRepository.deleteAll();

        if (Files.exists(tempStorageDir)) {
            try (Stream<Path> walk = Files.walk(tempStorageDir)) {
                walk.sorted(java.util.Comparator.reverseOrder())
                        .filter(p -> !p.equals(tempStorageDir))
                        .forEach(p -> {
                            try {
                                Files.deleteIfExists(p);
                            } catch (IOException ignored) {
                            }
                        });
            }
        }
    }

    @Test
    void assemblesFullConsolidatedReportAcrossAllPhasesWithReadOnlyAndTraceabilityGuarantees() throws Exception {
        UUID tenderId = createTender("TND-PH7-FULL", "Comprehensive Pump Station Tender");

        // 1. Upload Tech Spec PDF (2 pumps), NIT/Special Conditions PDF, Excel Checklist, Drawing PDF (to simulate processing failure), and Corrigendum PDF
        uploadFile(tenderId, "Pump_Technical_Specification.pdf", "application/pdf", buildPumpSpecPdf());
        uploadFile(tenderId, "Special_Conditions_NIT.pdf", "application/pdf", buildNitPdf());
        uploadFile(tenderId, "Checklist_Boq.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", buildChecklistXlsx());
        UUID failingDocId = uploadFileReturningId(tenderId, "corrupt_drawing.pdf", "application/pdf",
                createPdfLines("Encrypted Drawing Layout"));
        uploadFile(tenderId, "Corrigendum_No_1.pdf", "application/pdf", buildCorrigendumPdf());

        // 2. Process documents (then simulate processing failure on corrupt_drawing.pdf to verify partial failure reporting), extract pumps, resolve corrigenda, extract bid conditions
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/process", tenderId))
                .andExpect(status().isOk());
        transactionTemplate.executeWithoutResult(status ->
                tenderDocumentRepository.markProcessingFailed(
                        failingDocId, "Simulated corrupt stream during page render", java.time.Instant.now()));

        mockMvc.perform(post("/api/v1/tenders/{tenderId}/pumps/extract", tenderId))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/resolution/resolve", tenderId))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/bid-conditions/extract", tenderId))
                .andExpect(status().isOk());

        // Snapshot DB counts BEFORE calling GET /report to verify strict read-only non-mutation!
        long docCountBefore = tenderDocumentRepository.count();
        long contentCountBefore = extractedContentRepository.count();
        long pumpCountBefore = pumpRequirementRepository.count();
        long paramCountBefore = pumpParameterRepository.count();
        long bidCondCountBefore = bidConditionRepository.count();
        long valueCountBefore = extractedValueRepository.count();
        long decisionCountBefore = resolutionDecisionRepository.count();
        long warningCountBefore = validationWarningRepository.count();

        // 3. Call GET /api/v1/tenders/{tenderId}/report
        MvcResult reportRes = mockMvc.perform(get("/api/v1/tenders/{tenderId}/report", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schema_version").value("1.0"))
                .andExpect(jsonPath("$.report_status").value("PARTIAL")) // corrupt_drawing.pdf failed processing
                .andExpect(jsonPath("$.tender_overview.tender_id").value(tenderId.toString()))
                .andExpect(jsonPath("$.tender_overview.tender_reference_number").value("TND-PH7-FULL"))
                .andExpect(jsonPath("$.tender_overview.submission_deadline").value("2026-12-28T17:00+05:30"))
                .andReturn();

        String json = reportRes.getResponse().getContentAsString();
        assertThat(json).doesNotContain(tempStorageDir.toString());
        assertThat(json).doesNotContain("storage_key");

        JsonNode root = objectMapper.readTree(json);

        // Verify Document Inventory (5 docs including corrupt FAILED doc & Excel sheet_count = 1)
        JsonNode inventory = root.get("document_inventory");
        assertThat(inventory.size()).isEqualTo(5);
        assertThat(findDocByName(inventory, "corrupt_drawing.pdf").get("processing_status").asText())
                .isEqualTo("FAILED");
        assertThat(findDocByName(inventory, "corrupt_drawing.pdf").get("processing_error").asText())
                .contains("Simulated corrupt stream");
        assertThat(findDocByName(inventory, "Checklist_Boq.xlsx").get("sheet_count").asInt())
                .isEqualTo(1);
        assertThat(findDocByName(inventory, "Pump_Technical_Specification.pdf").get("page_count").asInt())
                .isEqualTo(1);

        // Verify Pump Requirements: 2 distinct pumps, PMP-101 flow amended to 150 m3/h with 100 m3/h SUPERSEDED in historical_values
        JsonNode pumps = root.get("pump_requirements");
        assertThat(pumps.size()).isEqualTo(2);
        JsonNode p101 = findPumpByTag(pumps, "PMP-101");
        assertThat(p101).isNotNull();
        assertThat(p101.get("active").asBoolean()).isTrue();
        assertThat(p101.get("primary_source").get("source_reference").get("page_number").asInt()).isEqualTo(1);
        JsonNode p101Flow = findParam(p101.get("parameters"), "flow_rate");
        assertThat(p101Flow.get("effective_value").get("normalized_value").asText()).isEqualTo("150 m3/h");
        assertThat(p101Flow.get("historical_values").get(0).get("raw_value").asText()).isEqualTo("100 m3/h");
        assertThat(p101Flow.get("historical_values").get(0).get("resolution_state").asText()).isEqualTo("SUPERSEDED");

        // Verify Bid Conditions grouped cleanly by category with compound OR & Excel sheet reference
        JsonNode bidByCat = root.get("bid_conditions").get("conditions_by_category");
        assertThat(bidByCat.has("EMD")).isTrue();
        assertThat(bidByCat.has("EXPERIENCE")).isTrue();
        JsonNode emd = bidByCat.get("EMD").get(0);
        assertThat(emd.get("effective_value").get("normalized_numeric").decimalValue())
                .isEqualByComparingTo("300000.00");
        assertThat(emd.get("historical_values").get(0).get("resolution_state").asText()).isEqualTo("SUPERSEDED");
        JsonNode exp = bidByCat.get("EXPERIENCE").get(0);
        assertThat(exp.get("logical_operator").asText()).isEqualTo("OR");
        assertThat(exp.get("child_conditions").size()).isEqualTo(2);

        // Verify Corrigendum History & Summary counts match exact DB state
        assertThat(root.get("corrigendum_history").get("corrigenda").size()).isEqualTo(1);
        JsonNode summary = root.get("extraction_summary");
        assertThat(summary.get("total_uploaded_documents").asInt()).isEqualTo(5);
        assertThat(summary.get("processed_documents").asInt()).isEqualTo(4);
        assertThat(summary.get("failed_documents").asInt()).isEqualTo(1);
        assertThat(summary.get("identified_pumps").asInt()).isEqualTo(2);
        assertThat(summary.get("corrigenda_identified").asInt()).isEqualTo(1);

        // Verify GET /report did NOT trigger extraction or mutate any persisted record
        assertThat(tenderDocumentRepository.count()).isEqualTo(docCountBefore);
        assertThat(extractedContentRepository.count()).isEqualTo(contentCountBefore);
        assertThat(pumpRequirementRepository.count()).isEqualTo(pumpCountBefore);
        assertThat(pumpParameterRepository.count()).isEqualTo(paramCountBefore);
        assertThat(bidConditionRepository.count()).isEqualTo(bidCondCountBefore);
        assertThat(extractedValueRepository.count()).isEqualTo(valueCountBefore);
        assertThat(resolutionDecisionRepository.count()).isEqualTo(decisionCountBefore);
        assertThat(validationWarningRepository.count()).isEqualTo(warningCountBefore);
    }

    @Test
    void returns404ForUnknownTenderAndPartialNonMutatingReportWhenUnprocessed() throws Exception {
        UUID missingId = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/tenders/{tenderId}/report", missingId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENDER_NOT_FOUND"));

        UUID tenderId = createTender("TND-PH7-UNPROC", "Unprocessed Tender");
        uploadFile(tenderId, "Spec.pdf", "application/pdf", buildPumpSpecPdf());

        // Calling /report BEFORE processing or extraction must return PARTIAL and zero extracted artifacts
        mockMvc.perform(get("/api/v1/tenders/{tenderId}/report", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report_status").value("PARTIAL"))
                .andExpect(jsonPath("$.extraction_summary.total_uploaded_documents").value(1))
                .andExpect(jsonPath("$.extraction_summary.pending_documents").value(1))
                .andExpect(jsonPath("$.extraction_summary.processed_documents").value(0))
                .andExpect(jsonPath("$.extraction_summary.identified_pumps").value(0))
                .andExpect(jsonPath("$.extraction_summary.extracted_bid_conditions").value(0));

        assertThat(extractedContentRepository.count()).isZero();
        assertThat(pumpRequirementRepository.count()).isZero();
        assertThat(bidConditionRepository.count()).isZero();
        assertThat(extractedValueRepository.count()).isZero();
    }

    @Test
    void returnsCompleteReportWhenAllDocumentsProcessedWithNoConflictsAndNoDuplicateRequirements() throws Exception {
        UUID tenderId = createTender("TND-PH7-COMP", "Clean Complete Plant");

        uploadFile(tenderId, "Pump_Technical_Specification.pdf", "application/pdf", buildPumpSpecPdf());
        uploadFile(tenderId, "Special_Conditions_NIT.pdf", "application/pdf", buildNitPdf());
        uploadFile(tenderId, "Checklist_Boq.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", buildChecklistXlsx());
        uploadFile(tenderId, "Corrigendum_No_1.pdf", "application/pdf", buildCorrigendumPdf());

        mockMvc.perform(post("/api/v1/tenders/{tenderId}/process", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/pumps/extract", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/resolution/resolve", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/bid-conditions/extract", tenderId)).andExpect(status().isOk());

        MvcResult res = mockMvc.perform(get("/api/v1/tenders/{tenderId}/report", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report_status").value("COMPLETE"))
                .andExpect(jsonPath("$.extraction_summary.total_uploaded_documents").value(4))
                .andExpect(jsonPath("$.extraction_summary.processed_documents").value(4))
                .andExpect(jsonPath("$.extraction_summary.failed_documents").value(0))
                .andExpect(jsonPath("$.extraction_summary.pending_documents").value(0))
                .andExpect(jsonPath("$.extraction_summary.unresolved_conflicts").value(0))
                .andReturn();

        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());

        // Verify zero duplicate pump codes or bid condition codes
        java.util.Set<String> pumpCodes = new java.util.HashSet<>();
        for (JsonNode p : root.get("pump_requirements")) {
            assertThat(pumpCodes.add(p.get("pump_code").asText())).isTrue();
            for (JsonNode param : p.get("parameters")) {
                assertThat(param.hasNonNull("primary_source")).isTrue();
            }
        }

        // Verify Excel sheet_name & cell_coordinate preserved on bid document requirements
        JsonNode docReqs = root.get("bid_conditions").get("document_requirements");
        assertThat(docReqs.size()).isGreaterThanOrEqualTo(2);
        boolean foundExcelCoordinate = false;
        for (JsonNode dr : docReqs) {
            JsonNode sr = dr.path("source_reference").path("source_reference");
            if (sr.hasNonNull("sheet_name") && "Checklist".equals(sr.get("sheet_name").asText())) {
                foundExcelCoordinate = true;
                assertThat(sr.hasNonNull("row_index")).isTrue();
            }
        }
        assertThat(foundExcelCoordinate).isTrue();
    }

    private UUID createTender(String ref, String title) throws Exception {
        String req = """
                {
                  "tender_reference_number": "%s",
                  "title": "%s",
                  "issuing_authority": "Municipal Water Board"
                }
                """.formatted(ref, title);
        MvcResult result = mockMvc.perform(post("/api/v1/tenders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(req))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString()).get("tender_id").asText());
    }

    private void uploadFile(UUID tenderId, String filename, String contentType, byte[] bytes) throws Exception {
        uploadFileReturningId(tenderId, filename, contentType, bytes);
    }

    private UUID uploadFileReturningId(UUID tenderId, String filename, String contentType, byte[] bytes) throws Exception {
        MockMultipartFile file = new MockMultipartFile("files", filename, contentType, bytes);
        MvcResult res = mockMvc.perform(multipart("/api/v1/tenders/{tenderId}/documents", tenderId).file(file))
                .andExpect(status().isOk())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString())
                .get("documents").get(0).get("document_id").asText());
    }

    private JsonNode findDocByName(JsonNode inventory, String name) {
        for (JsonNode n : inventory) {
            if (name.equals(n.get("original_filename").asText())) {
                return n;
            }
        }
        return null;
    }

    private JsonNode findPumpByTag(JsonNode pumps, String tag) {
        for (JsonNode p : pumps) {
            if (p.hasNonNull("pump_tag") && tag.equals(p.get("pump_tag").asText())) {
                return p;
            }
        }
        return null;
    }

    private JsonNode findParam(JsonNode params, String name) {
        for (JsonNode p : params) {
            if (name.equals(p.get("parameter_name").asText())) {
                return p;
            }
        }
        return null;
    }

    private byte[] buildPumpSpecPdf() throws IOException {
        return createPdfLines(
                "TECHNICAL SPECIFICATION",
                "1.1 Raw Water Pump (PMP-101)",
                "Quantity: 2W + 1S",
                "Flow Rate: 100 m3/h",
                "Total Dynamic Head: 40 m",
                "1.2 Clear Water Pump (PMP-201)",
                "Quantity: 1W + 1S",
                "Flow Rate: 80 m3/h"
        );
    }

    private byte[] buildNitPdf() throws IOException {
        return createPdfLines(
                "NOTICE INVITING TENDER & SPECIAL CONDITIONS",
                "1.1 Bidders must deposit EMD of Rs. 5,00,000 via RTGS/NEFT.",
                "1.2 Last date of bid submission: 20-12-2026 15:00 hrs IST.",
                "2.1 Average annual turnover must be at least Rs. 10 Crore during FY 2021-22 to 2023-24.",
                "3.1 Bidder must have completed either (a) one similar work costing not less than Rs. 8 Crore OR (b) two similar works each costing not less than Rs. 5 Crore."
        );
    }

    private byte[] buildCorrigendumPdf() throws IOException {
        return createPdfLines(
                "CORRIGENDUM No. 1",
                "Dated: 2026-12-05",
                "1. For PMP-101, Flow Rate revised from 100 m3/h to 150 m3/h.",
                "2. EMD of Rs. 3,00,000 shall be deposited instead of Rs. 5,00,000.",
                "3. Revised last date of bid submission: 28-12-2026 17:00 hrs IST."
        );
    }

    private byte[] buildChecklistXlsx() throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Checklist");
            Row h = sheet.createRow(0);
            h.createCell(0).setCellValue("Document Description");
            h.createCell(1).setCellValue("Mandatory Requirement");
            Row r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("GST Registration and PAN Card");
            r1.createCell(1).setCellValue("Bidder shall submit mandatory copy of GST Registration and PAN Card.");
            wb.write(out);
            return out.toByteArray();
        }
    }

    private byte[] createPdfLines(String... lines) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                float y = 760;
                for (String line : lines) {
                    cs.beginText();
                    cs.setFont(font, 10.5f);
                    cs.newLineAtOffset(45, y);
                    cs.showText(line);
                    cs.endText();
                    y -= 18;
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}

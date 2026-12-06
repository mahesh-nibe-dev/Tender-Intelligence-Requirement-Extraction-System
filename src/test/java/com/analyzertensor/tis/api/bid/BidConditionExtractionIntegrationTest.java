package com.analyzertensor.tis.api.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.ingestion.TestFileFixtures;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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

/**
 * End-to-end integration tests verifying ingestion -> processing -> Phase 5 resolution ->
 * Phase 6 bid condition extraction -> filtering -> source traceability -> idempotency ->
 * concurrency -> empty-content warning handling.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BidConditionExtractionIntegrationTest {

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
    void extractsBidConditionsAcrossPdfExcelAndCorrigendumWithFilteringIdempotencyAndTraceability() throws Exception {
        UUID tenderId = createTender("TND-PH6-E2E", "Regional Pumping Scheme");

        uploadFile(tenderId, "Special_Conditions_NIT.pdf", "application/pdf", buildNitPdf());
        uploadFile(tenderId, "Eligibility_Checklist.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", buildEligibilityXlsx());
        uploadFile(tenderId, "Corrigendum_No_1.pdf", "application/pdf", buildCorrigendumPdf());

        mockMvc.perform(post("/api/v1/tenders/{tenderId}/process", tenderId))
                .andExpect(status().isOk());

        // Reuse Phase 5 resolution first
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/resolution/resolve", tenderId))
                .andExpect(status().isOk());

        // Run Phase 6 extraction
        MvcResult extractRes = mockMvc.perform(post("/api/v1/tenders/{tenderId}/bid-conditions/extract", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tender_id").value(tenderId.toString()))
                .andExpect(jsonPath("$.condition_count").value(org.hamcrest.Matchers.greaterThanOrEqualTo(5)))
                .andExpect(jsonPath("$.document_requirement_count").value(org.hamcrest.Matchers.greaterThanOrEqualTo(4)))
                .andReturn();

        String body = extractRes.getResponse().getContentAsString();
        assertThat(body).doesNotContain(tempStorageDir.toString());

        JsonNode root = objectMapper.readTree(body);
        JsonNode conditions = root.get("bid_conditions");

        // Verify corrigendum-adjusted EMD preserves both original Rs. 5,00,000 (SUPERSEDED) & revised Rs. 3,00,000 (EFFECTIVE)
        JsonNode emdNode = findByCategory(conditions, "EMD");
        assertThat(emdNode).isNotNull();
        assertThat(emdNode.get("source_reference").get("source_reference_id").asText()).isNotBlank();
        assertThat(emdNode.get("normalized_amount").asText()).isEqualTo("300000.0");
        List<ExtractedValueEntity> allValues = extractedValueRepository.findAll();
        assertThat(allValues.stream()
                .filter(v -> v.getTargetId().equals(UUID.fromString(emdNode.get("id").asText())))
                .map(ExtractedValueEntity::getResolutionState))
                .contains(ResolutionState.EFFECTIVE, ResolutionState.SUPERSEDED);

        // Verify original & Phase 5/6 amended deadline both preserved with SUPERSEDED -> EFFECTIVE history
        JsonNode deadlineNode = findByCategory(conditions, "SUBMISSION_DEADLINE");
        assertThat(deadlineNode).isNotNull();
        assertThat(deadlineNode.get("event_timestamp_text").asText()).isEqualTo("2026-12-28T17:00+05:30");
        assertThat(deadlineNode.get("values").size()).isGreaterThanOrEqualTo(2);
        assertThat(allValues.stream()
                .filter(v -> v.getTargetId().equals(UUID.fromString(deadlineNode.get("id").asText())))
                .map(ExtractedValueEntity::getNormalizedValue))
                .contains("2026-12-20T15:00+05:30", "2026-12-28T17:00+05:30");

        // Verify nested OR compound conditions reconstruct without duplication when filtered by category
        MvcResult expFiltered = mockMvc.perform(get("/api/v1/tenders/{tenderId}/bid-conditions", tenderId)
                        .param("category", "EXPERIENCE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.condition_count").value(1))
                .andExpect(jsonPath("$.bid_conditions[0].logical_operator").value("OR"))
                .andExpect(jsonPath("$.bid_conditions[0].child_conditions.length()").value(2))
                .andReturn();
        JsonNode expNode = objectMapper.readTree(expFiltered.getResponse().getContentAsString()).get("bid_conditions").get(0);
        assertThat(expNode.get("child_conditions").get(0).get("required_count").asInt()).isEqualTo(1);
        assertThat(expNode.get("child_conditions").get(1).get("required_count").asInt()).isEqualTo(2);

        // Verify Excel sheet/cell source reference preserved on document requirements
        JsonNode docReqs = root.get("document_requirements");
        boolean hasExcelSheetRef = false;
        for (JsonNode dr : docReqs) {
            JsonNode sr = dr.get("source_reference");
            if (sr != null && sr.hasNonNull("sheet_name")) {
                hasExcelSheetRef = "Checklist".equals(sr.get("sheet_name").asText());
                if (hasExcelSheetRef) {
                    break;
                }
            }
        }
        assertThat(hasExcelSheetRef).isTrue();

        // Verify filtered GET endpoints for both ?category= and ?status=
        mockMvc.perform(get("/api/v1/tenders/{tenderId}/bid-conditions", tenderId)
                        .param("category", "FINANCIAL_QUALIFICATION")
                        .param("status", "EXTRACTED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.condition_count").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.bid_conditions[0].category").value("FINANCIAL_QUALIFICATION"))
                .andExpect(jsonPath("$.bid_conditions[0].extraction_status").value("EXTRACTED"));

        // Verify idempotency: repeated extraction produces identical row counts
        long condCount = bidConditionRepository.count();
        long docReqCount = bidDocumentRequirementRepository.count();
        long valCount = extractedValueRepository.count();
        long warnCount = validationWarningRepository.count();

        mockMvc.perform(post("/api/v1/tenders/{tenderId}/bid-conditions/extract", tenderId))
                .andExpect(status().isOk());

        assertThat(bidConditionRepository.count()).isEqualTo(condCount);
        assertThat(bidDocumentRequirementRepository.count()).isEqualTo(docReqCount);
        assertThat(extractedValueRepository.count()).isEqualTo(valCount);
        assertThat(validationWarningRepository.count()).isEqualTo(warnCount);
    }

    @Test
    void handlesConcurrentExtractionEmptyContentAnd404Cleanly() throws Exception {
        UUID missingId = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/bid-conditions/extract", missingId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENDER_NOT_FOUND"));

        // Empty-content tender emits NO_USABLE_CONTENT
        UUID emptyTenderId = createTender("TND-PH6-EMPTY", "Blank Pack");
        byte[] emptyXlsxBytes;
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.createSheet("Blank");
            wb.write(out);
            emptyXlsxBytes = out.toByteArray();
        }
        uploadFile(emptyTenderId, "blank.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", emptyXlsxBytes);
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/process", emptyTenderId))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/bid-conditions/extract", emptyTenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.condition_count").value(0))
                .andExpect(jsonPath("$.validation_warnings[0].warning_type").value(WarningType.NO_USABLE_CONTENT.name()));

        // Concurrent extraction requests on populated tender
        UUID concTenderId = createTender("TND-PH6-CONC", "Concurrent Bid Extraction");
        uploadFile(concTenderId, "Special_Conditions_NIT.pdf", "application/pdf", buildNitPdf());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/process", concTenderId))
                .andExpect(status().isOk());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Future<Integer> f1 = pool.submit(() -> {
            start.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(post("/api/v1/tenders/{tenderId}/bid-conditions/extract", concTenderId))
                    .andReturn().getResponse().getStatus();
        });
        Future<Integer> f2 = pool.submit(() -> {
            start.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(post("/api/v1/tenders/{tenderId}/bid-conditions/extract", concTenderId))
                    .andReturn().getResponse().getStatus();
        });
        start.countDown();

        assertThat(f1.get(15, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(f2.get(15, TimeUnit.SECONDS)).isEqualTo(200);
        pool.shutdown();

        assertThat(bidConditionRepository.findByTenderIdWithSourceOrderByConditionCodeAsc(concTenderId))
                .isNotEmpty();
    }

    private UUID createTender(String ref, String title) throws Exception {
        String req = """
                {
                  "tender_reference_number": "%s",
                  "title": "%s",
                  "issuing_authority": "Water Authority"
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
        MockMultipartFile file = new MockMultipartFile("files", filename, contentType, bytes);
        mockMvc.perform(multipart("/api/v1/tenders/{tenderId}/documents", tenderId).file(file))
                .andExpect(status().isOk());
    }

    private JsonNode findByCategory(JsonNode conditions, String category) {
        for (JsonNode n : conditions) {
            if (category.equals(n.get("category").asText())) {
                return n;
            }
        }
        return null;
    }

    private byte[] buildNitPdf() throws IOException {
        return createPdfLines(
                "NOTICE INVITING TENDER & SPECIAL CONDITIONS",
                "1.1 Bidders must deposit EMD of Rs. 5,00,000 via RTGS/NEFT (exempted for MSE/NSIC bidders).",
                "1.2 Tender Document Fee is Rs. 5,000 non-refundable via Online e-Payment.",
                "1.3 Last date of bid submission: 20-12-2026 15:00 hrs IST.",
                "1.4 Technical Bid Opening Date: 21-12-2026 11:00 hrs IST.",
                "1.5 Offer shall remain valid for 180 days from bid opening.",
                "2.1 Average annual turnover must be at least Rs. 10 Crore during FY 2021-22 to 2023-24.",
                "3.1 Bidder must have completed either (a) one similar work costing not less than Rs. 8 Crore OR (b) two similar works each costing not less than Rs. 5 Crore."
        );
    }

    private byte[] buildCorrigendumPdf() throws IOException {
        return createPdfLines(
                "CORRIGENDUM No. 1",
                "Dated: 2026-12-05",
                "1. EMD of Rs. 3,00,000 shall be deposited instead of Rs. 5,00,000.",
                "2. Revised last date of bid submission: 28-12-2026 17:00 hrs IST."
        );
    }

    private byte[] buildEligibilityXlsx() throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Checklist");
            Row h = sheet.createRow(0);
            h.createCell(0).setCellValue("Document Description");
            h.createCell(1).setCellValue("Requirement Status");

            Row r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("GST Registration and PAN Card copy");
            r1.createCell(1).setCellValue("Bidder shall submit mandatory copy of GST Registration and PAN Card.");

            Row r2 = sheet.createRow(2);
            r2.createCell(0).setCellValue("Audited Balance Sheets & Completion Certificates");
            r2.createCell(1).setCellValue("Bidder shall enclose Audited Balance Sheets, CA Certificate, and Completion Certificates.");

            Row r3 = sheet.createRow(3);
            r3.createCell(0).setCellValue("OEM Authorization");
            r3.createCell(1).setCellValue("Authorized dealers must submit OEM Authorization (MAF) if applicable.");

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

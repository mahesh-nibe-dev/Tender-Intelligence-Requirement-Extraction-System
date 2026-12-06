package com.analyzertensor.tis.api.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.ResolutionDecisionStatus;
import com.analyzertensor.tis.common.enums.ResolutionRule;
import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.ResolutionDecisionEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * End-to-end integration tests for Phase 8 JSON & PDF Report Download API
 * verifying export equivalence, PDF structure & text extraction, headers,
 * safe filenames, 404/400 handling, partial/empty states, and non-mutation.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReportExportIntegrationTest {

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
    void downloadsConsistentJsonAndPdfReportsAcrossAllSectionsWithoutMutation() throws Exception {
        UUID tenderId = createTender("WT/PH8/2026:01", "Integrated Pumping Station Export Test");

        uploadFile(tenderId, "Pump_Technical_Specification.pdf", "application/pdf", buildPumpSpecPdf());
        uploadFile(tenderId, "Special_Conditions_NIT.pdf", "application/pdf", buildNitPdf());
        uploadFile(tenderId, "Checklist_Boq.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", buildChecklistXlsx());
        uploadFile(tenderId, "Corrigendum_No_1.pdf", "application/pdf", buildCorrigendumPdf());

        mockMvc.perform(post("/api/v1/tenders/{tenderId}/process", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/pumps/extract", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/resolution/resolve", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/bid-conditions/extract", tenderId)).andExpect(status().isOk());

        // Snapshot DB counts before exports
        long docCountBefore = tenderDocumentRepository.count();
        long contentCountBefore = extractedContentRepository.count();
        long pumpCountBefore = pumpRequirementRepository.count();
        long paramCountBefore = pumpParameterRepository.count();
        long bidCondCountBefore = bidConditionRepository.count();
        long bidDocReqCountBefore = bidDocumentRequirementRepository.count();
        long valueCountBefore = extractedValueRepository.count();
        long decisionCountBefore = resolutionDecisionRepository.count();
        long warningCountBefore = validationWarningRepository.count();

        // 1. Fetch canonical GET /report
        MvcResult canonicalResult = mockMvc.perform(get("/api/v1/tenders/{tenderId}/report", tenderId))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode canonicalJson = objectMapper.readTree(canonicalResult.getResponse().getContentAsString());

        // 2. Download JSON (?format=json)
        MvcResult jsonDownload = mockMvc.perform(get("/api/v1/tenders/{tenderId}/report/download", tenderId)
                        .param("format", "json"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, Matchers.startsWith(MediaType.APPLICATION_JSON_VALUE)))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, Matchers.containsString("attachment")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        Matchers.containsString("tender-report-WT-PH8-2026-01.json")))
                .andReturn();

        String exportedJsonStr = jsonDownload.getResponse().getContentAsString();
        assertThat(exportedJsonStr).doesNotContain(tempStorageDir.toString());
        assertThat(exportedJsonStr).doesNotContain("storage_key");

        JsonNode exportedJson = objectMapper.readTree(exportedJsonStr);
        assertThat(exportedJson.get("schema_version")).isEqualTo(canonicalJson.get("schema_version"));
        assertThat(exportedJson.get("report_status")).isEqualTo(canonicalJson.get("report_status"));
        assertThat(exportedJson.get("tender_overview")).isEqualTo(canonicalJson.get("tender_overview"));
        assertThat(exportedJson.get("document_inventory")).isEqualTo(canonicalJson.get("document_inventory"));
        assertThat(exportedJson.get("pump_requirements")).isEqualTo(canonicalJson.get("pump_requirements"));
        assertThat(exportedJson.get("bid_conditions")).isEqualTo(canonicalJson.get("bid_conditions"));
        assertThat(exportedJson.get("corrigendum_history")).isEqualTo(canonicalJson.get("corrigendum_history"));
        assertThat(exportedJson.get("validation_warnings")).isEqualTo(canonicalJson.get("validation_warnings"));
        assertThat(exportedJson.get("extraction_summary")).isEqualTo(canonicalJson.get("extraction_summary"));

        // Verify omitted ?format defaults safely to json
        mockMvc.perform(get("/api/v1/tenders/{tenderId}/report/download", tenderId))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, Matchers.startsWith(MediaType.APPLICATION_JSON_VALUE)))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        Matchers.containsString("tender-report-WT-PH8-2026-01.json")));

        // 3. Download PDF (?format=pdf) and inspect actual PDF document structure & extracted text
        MvcResult pdfDownload = mockMvc.perform(get("/api/v1/tenders/{tenderId}/report/download", tenderId)
                        .param("format", "pdf"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PDF_VALUE))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, Matchers.containsString("attachment")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        Matchers.containsString("tender-report-WT-PH8-2026-01.pdf")))
                .andReturn();

        byte[] pdfBytes = pdfDownload.getResponse().getContentAsByteArray();
        assertThat(pdfDownload.getResponse().getContentLengthLong()).isEqualTo(pdfBytes.length);

        try (PDDocument pdfDoc = Loader.loadPDF(pdfBytes)) {
            int pageCount = pdfDoc.getNumberOfPages();
            assertThat(pageCount).isGreaterThanOrEqualTo(2);

            String pdfText = new PDFTextStripper().getText(pdfDoc);
            assertThat(pdfText).contains("TENDER INTELLIGENCE & REQUIREMENT EXTRACTION REPORT");
            assertThat(pdfText).contains("WT/PH8/2026:01");
            assertThat(pdfText).contains("Integrated Pumping Station Export Test");
            assertThat(pdfText).contains("REPORT STATUS: COMPLETE");
            assertThat(pdfText).contains("Pump_Technical_Specification.pdf");
            assertThat(pdfText).contains("Checklist_Boq.xlsx");
            assertThat(pdfText).contains("PMP-101");
            assertThat(pdfText).contains("PMP-201");
            assertThat(pdfText).contains("150 m3/h");
            assertThat(pdfText).contains("100 m3/h");
            assertThat(pdfText).contains("SUPERSEDED");
            assertThat(pdfText).contains("[OR GROUP]");
            assertThat(pdfText).contains("GST Registration and PAN Card");
            assertThat(pdfText).contains("Sheet: Checklist");
            assertThat(pdfText).contains("Page 1 of " + pageCount);
            assertThat(pdfText).doesNotContain(tempStorageDir.toString());
        }

        // Verify exports performed zero database mutations and triggered zero extractions
        assertThat(tenderDocumentRepository.count()).isEqualTo(docCountBefore);
        assertThat(extractedContentRepository.count()).isEqualTo(contentCountBefore);
        assertThat(pumpRequirementRepository.count()).isEqualTo(pumpCountBefore);
        assertThat(pumpParameterRepository.count()).isEqualTo(paramCountBefore);
        assertThat(bidConditionRepository.count()).isEqualTo(bidCondCountBefore);
        assertThat(bidDocumentRequirementRepository.count()).isEqualTo(bidDocReqCountBefore);
        assertThat(extractedValueRepository.count()).isEqualTo(valueCountBefore);
        assertThat(resolutionDecisionRepository.count()).isEqualTo(decisionCountBefore);
        assertThat(validationWarningRepository.count()).isEqualTo(warningCountBefore);
    }

    @Test
    void handlesErrorsEmptyAndPartialTendersWithoutTriggeringExtraction() throws Exception {
        UUID missingId = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/tenders/{tenderId}/report/download", missingId).param("format", "pdf"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENDER_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/tenders/{tenderId}/report/download", missingId).param("format", "json"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENDER_NOT_FOUND"));

        UUID tenderId = createTender("../../unsafe/ref\r\n", "Empty And Partial Export Tender");

        // Unsupported formats -> 400
        for (String badFormat : List.of("csv", "xml", "xlsx", "  ")) {
            mockMvc.perform(get("/api/v1/tenders/{tenderId}/report/download", tenderId)
                            .param("format", badFormat))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("UNSUPPORTED_EXPORT_FORMAT"));
        }

        // Empty tender -> valid JSON & PDF with safe fallback filename and PARTIAL status
        MvcResult emptyPdfRes = mockMvc.perform(get("/api/v1/tenders/{tenderId}/report/download", tenderId)
                        .param("format", "pdf"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        Matchers.not(Matchers.containsString(".."))))
                .andReturn();

        try (PDDocument doc = Loader.loadPDF(emptyPdfRes.getResponse().getContentAsByteArray())) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("REPORT STATUS: PARTIAL");
            assertThat(text).contains("No documents have been uploaded");
        }

        // Upload 1 unprocessed document -> /download must remain read-only and NOT trigger processing
        uploadFile(tenderId, "Unprocessed_Spec.pdf", "application/pdf", buildPumpSpecPdf());

        MvcResult partialJson = mockMvc.perform(get("/api/v1/tenders/{tenderId}/report/download", tenderId)
                        .param("format", "json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report_status").value("PARTIAL"))
                .andExpect(jsonPath("$.extraction_summary.pending_documents").value(1))
                .andExpect(jsonPath("$.extraction_summary.processed_documents").value(0))
                .andReturn();
        assertThat(partialJson.getResponse().getContentAsString()).contains("Unprocessed_Spec.pdf");

        MvcResult partialPdf = mockMvc.perform(get("/api/v1/tenders/{tenderId}/report/download", tenderId)
                        .param("format", "pdf"))
                .andExpect(status().isOk())
                .andReturn();
        try (PDDocument doc = Loader.loadPDF(partialPdf.getResponse().getContentAsByteArray())) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("REPORT STATUS: PARTIAL / REQUIRES REVIEW");
            assertThat(text).contains("Unprocessed_Spec.pdf");
        }

        List<TenderDocumentEntity> docs = tenderDocumentRepository.findByTenderIdOrderByUploadedAtAsc(tenderId);
        assertThat(docs).hasSize(1);
        assertThat(docs.get(0).getProcessingStatus()).isEqualTo(DocumentProcessingStatus.PENDING);
        assertThat(extractedContentRepository.count()).isZero();
        assertThat(pumpRequirementRepository.count()).isZero();
    }

    @Test
    void preservesConflictingWithdrawnUnicodeAndLongContentInBothFormatsEndToEnd() throws Exception {
        UUID tenderId = createTender("TND-PH8-CONF-UNI", "Spécification Pompe ≥ 150 m³/h @ 45°C");
        String longUnicodeClause = "LONG-UNICODE-CLAUSE-BEGIN "
                + "Bidders submitting industrial equipment at 45°C (débit ≥ 150 m³/h ± 5%, €25,000 fee) "
                + "shall furnish full hydraulic curves and test certificates. "
                + ("Mandatory QA compliance clause spanning extended multi-line tender table cells. ").repeat(16)
                + "LONG-UNICODE-CLAUSE-END";

        uploadFile(tenderId, "Unicode_Long_Spec.pdf", "application/pdf", createUnicodePdfLines(
                "TECHNICAL SPECIFICATION",
                "1.1 Centrifugal Pump (PMP-301)",
                "Quantity: 1W + 1S",
                "Flow Rate: 120 m3/h",
                "Total Dynamic Head: 55 m",
                "Working Temperature: 45°C"
        ));
        uploadFile(tenderId, "Special_Conditions.pdf", "application/pdf", createUnicodePdfLines(
                "SPECIAL CONDITIONS",
                "1.1 EMD of Rs. 2,00,000 shall be deposited.",
                "2.1 " + longUnicodeClause
        ));

        mockMvc.perform(post("/api/v1/tenders/{tenderId}/process", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/pumps/extract", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/resolution/resolve", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/bid-conditions/extract", tenderId)).andExpect(status().isOk());

        // Inject one WITHDRAWN parameter & one equal-precedence CONFLICTING decision directly in ledger to verify end-to-end rendering
        transactionTemplate.executeWithoutResult(status -> {
            TenderEntity tender = tenderRepository.findById(tenderId).orElseThrow();
            List<UUID> pumpIds = pumpRequirementRepository.findByTenderIdWithSourceOrderByPumpCodeAsc(tenderId)
                    .stream().map(com.analyzertensor.tis.persistence.entity.PumpRequirementEntity::getId).toList();
            List<PumpParameterEntity> params = pumpParameterRepository
                    .findByPumpRequirementIdInOrderByParameterGroupAscParameterNameAsc(pumpIds);
            assertThat(params).hasSizeGreaterThanOrEqualTo(2);

            PumpParameterEntity withdrawnParam = params.get(0);
            PumpParameterEntity conflictParam = params.get(1);
            List<ExtractedValueEntity> allParamVals = extractedValueRepository.findByTenderIdAndTargetTypeInWithSource(
                    tenderId, List.of(com.analyzertensor.tis.common.enums.ExtractedValueTargetType.PUMP_PARAMETER));

            ExtractedValueEntity wSrcVal = allParamVals.stream()
                    .filter(v -> v.getTargetId().equals(withdrawnParam.getId()))
                    .findFirst().orElseThrow();
            wSrcVal.setResolutionState(ResolutionState.WITHDRAWN);
            extractedValueRepository.save(wSrcVal);

            ExtractedValueEntity c1 = allParamVals.stream()
                    .filter(v -> v.getTargetId().equals(conflictParam.getId()))
                    .findFirst().orElseThrow();
            c1.setResolutionState(ResolutionState.CONFLICTING);
            extractedValueRepository.save(c1);

            ExtractedValueEntity c2 = new ExtractedValueEntity(
                    UUID.randomUUID(), tender, c1.getSourceReference(),
                    com.analyzertensor.tis.common.enums.ExtractedValueTargetType.PUMP_PARAMETER,
                    conflictParam.getId(), "99 m (equal-rank alt)", "99 m", new BigDecimal("99"),
                    "m", "m", ExtractionValueStatus.EXTRACTED, (short) 4, ResolutionState.CONFLICTING,
                    null, new BigDecimal("0.90"), "Alt head 99 m", null);
            extractedValueRepository.save(c2);

            String candidateIdsJson;
            try {
                candidateIdsJson = objectMapper.writeValueAsString(List.of(c1.getId(), c2.getId()));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }

            resolutionDecisionRepository.save(new ResolutionDecisionEntity(
                    UUID.randomUUID(), tender,
                    com.analyzertensor.tis.common.enums.ExtractedValueTargetType.PUMP_PARAMETER,
                    conflictParam.getId(), "PMP-301 :: " + conflictParam.getParameterName(),
                    ResolutionDecisionStatus.CONFLICTING, ResolutionRule.EQUAL_PRECEDENCE_CONFLICT,
                    null, null, candidateIdsJson,
                    "Rank 4 vs Rank 4", "NO_AMENDMENT",
                    "Conflicting equal-precedence candidates retained", "Requires engineer review",
                    Instant.now()));

            // Enrich extracted bid condition with full 1,500+ char clause text to verify multi-page unclipped HTTP PDF streaming
            List<com.analyzertensor.tis.persistence.entity.BidConditionEntity> conds =
                    bidConditionRepository.findByTenderIdWithSourceOrderByConditionCodeAsc(tenderId);
            if (!conds.isEmpty()) {
                com.analyzertensor.tis.persistence.entity.BidConditionEntity c = conds.get(0);
                org.springframework.test.util.ReflectionTestUtils.setField(c, "originalText", longUnicodeClause);
                bidConditionRepository.save(c);
            }
        });

        MvcResult jsonRes = mockMvc.perform(get("/api/v1/tenders/{tenderId}/report/download", tenderId)
                        .param("format", "json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report_status").value("PARTIAL"))
                .andReturn();

        JsonNode jsonRoot = objectMapper.readTree(jsonRes.getResponse().getContentAsString());
        assertThat(jsonRoot.get("extraction_summary").get("unresolved_conflicts").asInt()).isGreaterThanOrEqualTo(1);
        JsonNode pumpParams = jsonRoot.get("pump_requirements").get(0).get("parameters");
        boolean foundWithdrawn = false;
        boolean foundConflicting = false;
        for (JsonNode p : pumpParams) {
            if (p.get("withdrawn").asBoolean()) {
                foundWithdrawn = true;
                assertThat(p.has("effective_value")).isFalse();
            }
            if (!p.get("conflicting_values").isEmpty()) {
                foundConflicting = true;
                assertThat(p.get("conflicting_values").size()).isGreaterThanOrEqualTo(2);
            }
        }
        assertThat(foundWithdrawn).isTrue();
        assertThat(foundConflicting).isTrue();

        MvcResult pdfRes = mockMvc.perform(get("/api/v1/tenders/{tenderId}/report/download", tenderId)
                        .param("format", "pdf"))
                .andExpect(status().isOk())
                .andReturn();

        try (PDDocument pdfDoc = Loader.loadPDF(pdfRes.getResponse().getContentAsByteArray())) {
            assertThat(pdfDoc.getNumberOfPages()).isGreaterThanOrEqualTo(2);
            String pdfText = new PDFTextStripper().getText(pdfDoc);
            assertThat(pdfText).contains("REPORT STATUS: PARTIAL / REQUIRES REVIEW");
            assertThat(pdfText).contains("WITHDRAWN");
            assertThat(pdfText).contains("99 m (equal-rank alt)");
            assertThat(pdfText).contains("LONG-UNICODE-CLAUSE-BEGIN");
            assertThat(pdfText).contains("LONG-UNICODE-CLAUSE-END");
            assertThat(pdfText).contains("45°C");
        }
    }

    private UUID createTender(String ref, String title) throws Exception {
        String req = objectMapper.writeValueAsString(java.util.Map.of(
                "tender_reference_number", ref,
                "title", title,
                "issuing_authority", "Regional Water Board"
        ));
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

    private byte[] buildPumpSpecPdf() throws IOException {
        return createUnicodePdfLines(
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
        return createUnicodePdfLines(
                "NOTICE INVITING TENDER & SPECIAL CONDITIONS",
                "1.1 Bidders must deposit EMD of Rs. 5,00,000 via RTGS/NEFT.",
                "1.2 Last date of bid submission: 20-12-2026 15:00 hrs IST.",
                "2.1 Average annual turnover must be at least Rs. 10 Crore during FY 2021-22 to 2023-24.",
                "3.1 Bidder must have completed either (a) one similar work costing not less than Rs. 8 Crore OR (b) two similar works each costing not less than Rs. 5 Crore."
        );
    }

    private byte[] buildCorrigendumPdf() throws IOException {
        return createUnicodePdfLines(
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

    private byte[] createUnicodePdfLines(String... lines) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (var fontStream = getClass().getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf");
                 PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                PDType0Font font = PDType0Font.load(doc, fontStream, true);
                float y = 760;
                for (String line : lines) {
                    if (line.length() <= 165) {
                        cs.beginText();
                        cs.setFont(font, 8.0f);
                        cs.newLineAtOffset(30, y);
                        cs.showText(line);
                        cs.endText();
                        y -= 13;
                        continue;
                    }
                    int idx = 0;
                    while (idx < line.length()) {
                        int end = Math.min(line.length(), idx + 115);
                        if (end < line.length()) {
                            int spaceIdx = line.lastIndexOf(' ', end);
                            if (spaceIdx > idx) {
                                end = spaceIdx;
                            }
                        }
                        String chunk = line.substring(idx, end).trim();
                        if (!chunk.isEmpty()) {
                            cs.beginText();
                            cs.setFont(font, 8.0f);
                            cs.newLineAtOffset(30, y);
                            cs.showText(chunk);
                            cs.endText();
                            y -= 13;
                        }
                        idx = end;
                        while (idx < line.length() && line.charAt(idx) == ' ') {
                            idx++;
                        }
                        if (y < 50) {
                            break;
                        }
                    }
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}

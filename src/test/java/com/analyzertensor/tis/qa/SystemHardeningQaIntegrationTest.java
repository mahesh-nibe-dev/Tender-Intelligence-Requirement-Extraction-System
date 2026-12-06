package com.analyzertensor.tis.qa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.analyzertensor.tis.ingestion.storage.FileStorageService;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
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
import com.analyzertensor.tis.tender.TenderService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Phase 9 system-wide QA and production-readiness verification suite covering:
 * full E2E workflow, security upload & API input validation, ZipSlip & control-char filename rejection,
 * Corrigendum resolution null-source resilience & idempotency, transaction rollback, and concurrency safety.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SystemHardeningQaIntegrationTest {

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
    private TenderService tenderService;

    @Autowired
    private FileStorageService fileStorageService;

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
    private PlatformTransactionManager transactionManager;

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
    void enforcesApiInputValidationSecurityUploadGuardsAndFullEndToEndWorkflowIdempotency() throws Exception {
        // 1. API contract error handling: malformed JSON, bean validation, invalid UUID, unknown tender
        mockMvc.perform(post("/api/v1/tenders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST_BODY"));

        mockMvc.perform(post("/api/v1/tenders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + "A".repeat(513) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/tenders/not-a-uuid/report"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        mockMvc.perform(get("/api/v1/tenders/{id}/report", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENDER_NOT_FOUND"));

        // 2. Create valid tender workspace
        MvcResult createRes = mockMvc.perform(post("/api/v1/tenders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tender_reference_number\":\"QA-2026-E2E\",\"title\":\"Water Supply Pumping Plant\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID tenderId = UUID.fromString(
                objectMapper.readTree(createRes.getResponse().getContentAsString()).get("tender_id").asText());

        // 3. Mixed malicious + unsupported + duplicate + valid documents in pack
        byte[] specPdf = createPdfLines(
                "TECHNICAL SPECIFICATION",
                "1.1 Raw Water Pump (PMP-101)",
                "Flow Rate: 120 m3/h",
                "Total Dynamic Head: 42 m",
                "1.2 Standalone Induction Motor",
                "Rating: 75 kW",
                "Note: Overhead crane inside pump house for maintenance."
        );
        byte[] nitPdf = createPdfLines(
                "NOTICE INVITING TENDER",
                "1.1 Estimated cost of work: Rs. 50 Crore.",
                "2.1 Bidders must deposit EMD of Rs. 5,00,000.",
                "2.2 Average annual turnover must be at least Rs. 15 Crore.",
                "2.3 Last date of bid submission: 22-12-2026 16:00 hrs IST."
        );
        byte[] checklistXlsx = buildChecklistXlsx();
        byte[] corrPdf = createPdfLines(
                "CORRIGENDUM No. 1",
                "Dated: 2026-12-06",
                "1. For PMP-101, Flow Rate revised from 120 m3/h to 160 m3/h.",
                "2. Revised last date of bid submission: 30-12-2026 17:00 hrs IST."
        );

        MockMultipartFile validSpec = new MockMultipartFile("files", "TechSpec.pdf", "application/pdf", specPdf);
        MockMultipartFile dupSpec = new MockMultipartFile("files", "TechSpec_Copy.pdf", "application/pdf", specPdf);
        MockMultipartFile validNit = new MockMultipartFile("files", "NIT.pdf", "application/pdf", nitPdf);
        MockMultipartFile validXlsx = new MockMultipartFile("files", "Checklist.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", checklistXlsx);
        MockMultipartFile validCorr = new MockMultipartFile("files", "Corrigendum1.pdf", "application/pdf", corrPdf);
        MockMultipartFile crlfInjectionPdf = new MockMultipartFile(
                "files", "bad\r\nInjected.pdf", "application/pdf", specPdf);
        MockMultipartFile docxRejected = new MockMultipartFile(
                "files", "spec.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "PK\u0003\u0004dummy".getBytes(StandardCharsets.UTF_8));
        MockMultipartFile zipSlipXlsx = new MockMultipartFile(
                "files", "zipslip.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                buildZipSlipArchive());

        MvcResult uploadRes = mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId)
                        .file(validSpec)
                        .file(dupSpec)
                        .file(validNit)
                        .file(validXlsx)
                        .file(validCorr)
                        .file(crlfInjectionPdf)
                        .file(docxRejected)
                        .file(zipSlipXlsx))
                .andExpect(status().isMultiStatus())
                .andExpect(jsonPath("$.accepted_count").value(4))
                .andExpect(jsonPath("$.duplicate_count").value(1))
                .andExpect(jsonPath("$.rejected_count").value(3))
                .andReturn();

        JsonNode uploadDocs = objectMapper.readTree(uploadRes.getResponse().getContentAsString()).get("documents");
        assertThat(findDocMessage(uploadDocs, "spec.docx")).contains("Unsupported");
        assertThat(findDocMessage(uploadDocs, "zipslip.xlsx")).contains("unsafe entry path");

        // Ensure CR/LF injected filename never persisted raw newline characters in DB
        List<TenderDocumentEntity> persistedDocs = tenderDocumentRepository.findByTenderIdOrderByUploadedAtAsc(tenderId);
        assertThat(persistedDocs).allSatisfy(d -> {
            assertThat(d.getOriginalFilename()).doesNotContain("\r").doesNotContain("\n");
        });

        // 4. Process -> Extract Pumps -> Resolve Corrigenda -> Extract Bid Conditions -> Repeat Resolution Idempotently!
        mockMvc.perform(post("/api/v1/tenders/{id}/process", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{id}/pumps/extract", tenderId)).andExpect(status().isOk());

        // Notice TechSpec.pdf PMP-101 intentionally lacked a Quantity line (synthesized NOT_STATED value with null source_reference).
        // Verify Phase 5 /resolution/resolve handles null source references cleanly on initial run AND idempotent re-run!
        mockMvc.perform(post("/api/v1/tenders/{id}/resolution/resolve", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{id}/bid-conditions/extract", tenderId)).andExpect(status().isOk());

        long pumpsAfterFirstRun = pumpRequirementRepository.count();
        long valuesAfterFirstRun = extractedValueRepository.count();
        long decisionsAfterFirstRun = resolutionDecisionRepository.count();
        long conditionsAfterFirstRun = bidConditionRepository.count();

        // Re-run extraction + resolution to confirm idempotency
        mockMvc.perform(post("/api/v1/tenders/{id}/pumps/extract", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{id}/resolution/resolve", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{id}/bid-conditions/extract", tenderId)).andExpect(status().isOk());

        assertThat(pumpRequirementRepository.count()).isEqualTo(pumpsAfterFirstRun);
        assertThat(resolutionDecisionRepository.count()).isEqualTo(decisionsAfterFirstRun);
        assertThat(bidConditionRepository.count()).isEqualTo(conditionsAfterFirstRun);
        assertThat(extractedValueRepository.count()).isEqualTo(valuesAfterFirstRun);

        // Verify standalone motor and incidental crane in pump house were NOT misclassified as pumps
        MvcResult pumpsRes = mockMvc.perform(get("/api/v1/tenders/{id}/pumps", tenderId))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode pumpReqs = objectMapper.readTree(pumpsRes.getResponse().getContentAsString()).get("pump_requirements");
        assertThat(pumpReqs).hasSize(1);
        assertThat(pumpReqs.get(0).get("pump_tag").asText()).isEqualTo("PMP-101");

        // 5. Verify Consolidated Report, JSON Export, and PDF Export parity & non-mutation
        MvcResult reportRes = mockMvc.perform(get("/api/v1/tenders/{id}/report", tenderId))
                .andExpect(status().isOk())
                .andReturn();
        MvcResult jsonExportRes = mockMvc.perform(get("/api/v1/tenders/{id}/report/download", tenderId)
                        .param("format", "json"))
                .andExpect(status().isOk())
                .andReturn();
        MvcResult pdfExportRes = mockMvc.perform(get("/api/v1/tenders/{id}/report/download", tenderId)
                        .param("format", "pdf"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode reportJson = objectMapper.readTree(reportRes.getResponse().getContentAsString());
        JsonNode downloadJson = objectMapper.readTree(jsonExportRes.getResponse().getContentAsString());
        assertThat(downloadJson.get("pump_requirements")).isEqualTo(reportJson.get("pump_requirements"));
        assertThat(downloadJson.get("bid_conditions")).isEqualTo(reportJson.get("bid_conditions"));
        assertThat(downloadJson.get("extraction_summary")).isEqualTo(reportJson.get("extraction_summary"));

        try (PDDocument pdf = Loader.loadPDF(pdfExportRes.getResponse().getContentAsByteArray())) {
            String text = new PDFTextStripper().getText(pdf);
            assertThat(text).contains("QA-2026-E2E");
            assertThat(text).contains("PMP-101");
            assertThat(text).contains("160 m3/h");
            assertThat(text).contains("120 m3/h");
            assertThat(text).doesNotContain(tempStorageDir.toString());
        }

        // Downloads must never mutate persisted database counts
        assertThat(pumpRequirementRepository.count()).isEqualTo(pumpsAfterFirstRun);
        assertThat(extractedValueRepository.count()).isEqualTo(valuesAfterFirstRun);
    }

    @Test
    void rollsBackTransactionsCleanlyAndMaintainsConsistencyUnderConcurrentResolution() throws Exception {
        // 1. Verify transaction rollback behavior on TenderService
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        assertThatThrownBy(() -> txTemplate.executeWithoutResult(status -> {
            tenderService.createTender("Rollback Test", "QA-ROLLBACK", "Board");
            throw new IllegalStateException("Forced rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(tenderRepository.count()).isZero();

        // 2. Verify concurrent uploads & concurrent resolution serialize cleanly without duplicate records
        UUID tenderId = tenderService.createTender("Concurrent QA Tender", "QA-CONC-01", "Board").getId();
        byte[] specPdf = createPdfLines(
                "TECHNICAL SPECIFICATION",
                "1.1 Raw Water Pump (PMP-101)",
                "Quantity: 2W + 1S",
                "Flow Rate: 100 m3/h",
                "Total Dynamic Head: 35 m"
        );
        MockMultipartFile file = new MockMultipartFile("files", "Spec.pdf", "application/pdf", specPdf);
        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId).file(file))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{id}/process", tenderId)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{id}/pumps/extract", tenderId)).andExpect(status().isOk());

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                tasks.add(() -> mockMvc.perform(post("/api/v1/tenders/{id}/resolution/resolve", tenderId))
                        .andReturn().getResponse().getStatus());
            }
            List<Future<Integer>> futures = pool.invokeAll(tasks);
            for (Future<Integer> f : futures) {
                assertThat(f.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdown();
        }

        assertThat(pumpRequirementRepository.count()).isEqualTo(1);
        assertThat(resolutionDecisionRepository.count()).isEqualTo(3);

        // Verify local file storage traversal guard cannot escape root
        assertThatThrownBy(() -> fileStorageService.openStream("../outside.txt"))
                .isInstanceOf(RuntimeException.class);
    }

    private String findDocMessage(JsonNode docs, String filename) {
        for (JsonNode d : docs) {
            if (filename.equals(d.get("filename").asText())) {
                return d.get("message").asText();
            }
        }
        return "";
    }

    private byte[] buildZipSlipArchive() throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("xl/workbook.xml"));
            zos.write("<workbook/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("../../outside-evil.txt"));
            zos.write("evil".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.finish();
            return out.toByteArray();
        }
    }

    private byte[] buildChecklistXlsx() throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Checklist");
            Row h = sheet.createRow(0);
            h.createCell(0).setCellValue("Document Description");
            h.createCell(1).setCellValue("Mandatory Requirement");
            Row r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("ISO 9001 Certificate");
            r1.createCell(1).setCellValue("Bidder must submit mandatory copy of ISO 9001 Certificate.");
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
                    cs.setFont(font, 9.5f);
                    cs.newLineAtOffset(40, y);
                    cs.showText(line);
                    cs.endText();
                    y -= 16;
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}

package com.analyzertensor.tis.api.corrigendum;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.analyzertensor.tis.common.enums.ResolutionState;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.repository.AmendmentItemRepository;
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
 * End-to-end integration tests for Phase 5 corrigendum identification, precedence resolution,
 * historical evidence preservation, idempotency, concurrency safety, and REST endpoints.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CorrigendumResolutionIntegrationTest {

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

    @BeforeEach
    void cleanDatabaseAndStorage() throws IOException {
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
    void fullPipelineResolvesCorrigendaClarificationsWithdrawalsAndPreservesHistory() throws Exception {
        UUID tenderId = createTender("TND-PH5-E2E", "Municipal Water Supply Pumping Station");

        // 1. Upload baseline Technical Specification PDF (PMP-101 and PMP-201)
        uploadPdf(tenderId, "Pump_Technical_Specification.pdf", buildSpecPdf());

        // 2. Process baseline documents and extract pumps BEFORE uploading later corrigenda
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/process", tenderId))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/pumps/extract", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pump_count").value(2));

        // 3. Upload Corrigendum 1, Corrigendum 2, and Pre-Bid Clarification, then process documents
        uploadPdf(tenderId, "Corrigendum_No_1.pdf", buildCorrigendum1Pdf());
        uploadPdf(tenderId, "Corrigendum_No_2.pdf", buildCorrigendum2Pdf());
        uploadPdf(tenderId, "PreBid_Clarification_3.pdf", buildClarificationPdf());

        mockMvc.perform(post("/api/v1/tenders/{tenderId}/process", tenderId))
                .andExpect(status().isOk());

        // 4. Execute Phase 5 resolution
        MvcResult resolveResult = mockMvc.perform(post("/api/v1/tenders/{tenderId}/resolution/resolve", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tender_id").value(tenderId.toString()))
                .andExpect(jsonPath("$.corrigendum_count").value(3))
                .andReturn();

        String body = resolveResult.getResponse().getContentAsString();
        assertThat(body).doesNotContain(tempStorageDir.toString());

        JsonNode root = objectMapper.readTree(body);
        // Verify PMP-101 Flow Rate was amended across Corrigendum 1 (125) -> Corrigendum 2 (150 m3/h EFFECTIVE)
        // and PMP-101 Quantity changed from 2W + 1S (3) -> 3W + 1S (4), while PMP-201 stays untouched!
        JsonNode pumps = root.get("effective_pumps");
        assertThat(pumps.size()).isEqualTo(2);

        JsonNode p101 = findPumpByTag(pumps, "PMP-101");
        assertThat(p101).isNotNull();
        assertThat(p101.get("quantity_value").asInt()).isEqualTo(4);
        JsonNode p101Flow = findParamByName(p101.get("parameters"), "flow_rate");
        assertThat(p101Flow.get("normalized_value").asText()).isEqualTo("150 m3/h");
        assertThat(p101Flow.get("unit_normalized").asText()).isEqualTo("m3/h");
        assertThat(p101Flow.get("resolution_state").asText()).isEqualTo("EFFECTIVE");

        JsonNode p201 = findPumpByTag(pumps, "PMP-201");
        assertThat(p201).isNotNull();
        JsonNode p201Flow = findParamByName(p201.get("parameters"), "flow_rate");
        assertThat(p201Flow.get("normalized_value").asText()).isEqualTo("80 m3/h");
        assertThat(p201Flow.get("unit_normalized").asText()).isEqualTo("m3/h");
        assertThat(p201Flow.get("resolution_state").asText()).isEqualTo("EFFECTIVE");

        // Verify ALL historical extracted_values remain persisted (never deleted!)
        List<ExtractedValueEntity> allLedger = extractedValueRepository.findAll();
        assertThat(allLedger.stream().map(ExtractedValueEntity::getRawValue))
                .contains("100 m3/h", "125 m3/h", "150 m3/h");
        assertThat(allLedger.stream()
                .filter(v -> "100 m3/h".equals(v.getRawValue()) || "125 m3/h".equals(v.getRawValue()))
                .allMatch(v -> v.getResolutionState() == ResolutionState.SUPERSEDED)).isTrue();

        // Verify read endpoints work cleanly
        mockMvc.perform(get("/api/v1/tenders/{tenderId}/resolution", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.corrigendum_count").value(3));

        mockMvc.perform(get("/api/v1/tenders/{tenderId}/corrigenda", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.corrigendum_count").value(3));

        mockMvc.perform(get("/api/v1/tenders/{tenderId}/resolution/conflicts", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unresolved_amendment_count").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

        // 5. Idempotency check: re-run resolution and assert counts remain strictly identical
        long corrCountBefore = corrigendumRepository.count();
        long amendCountBefore = amendmentItemRepository.count();
        long valueCountBefore = extractedValueRepository.count();
        long decisionCountBefore = resolutionDecisionRepository.count();
        long warningCountBefore = validationWarningRepository.count();

        mockMvc.perform(post("/api/v1/tenders/{tenderId}/resolution/resolve", tenderId))
                .andExpect(status().isOk());

        assertThat(corrigendumRepository.count()).isEqualTo(corrCountBefore);
        assertThat(amendmentItemRepository.count()).isEqualTo(amendCountBefore);
        assertThat(extractedValueRepository.count()).isEqualTo(valueCountBefore);
        assertThat(resolutionDecisionRepository.count()).isEqualTo(decisionCountBefore);
        assertThat(validationWarningRepository.count()).isEqualTo(warningCountBefore);
    }

    @Test
    void concurrentResolutionRequestsAreSerializedWithoutDuplicationAndUnknownTenderReturns404() throws Exception {
        UUID missingId = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/resolution/resolve", missingId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENDER_NOT_FOUND"));

        UUID tenderId = createTender("TND-PH5-CONC", "Concurrent Resolution Plant");
        uploadPdf(tenderId, "Pump_Technical_Specification.pdf", buildSpecPdf());
        uploadPdf(tenderId, "Corrigendum_No_1.pdf", buildCorrigendum1Pdf());

        mockMvc.perform(post("/api/v1/tenders/{tenderId}/process", tenderId))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tenders/{tenderId}/pumps/extract", tenderId))
                .andExpect(status().isOk());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startLatch = new CountDownLatch(1);
        Future<Integer> f1 = pool.submit(() -> {
            startLatch.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(post("/api/v1/tenders/{tenderId}/resolution/resolve", tenderId))
                    .andReturn().getResponse().getStatus();
        });
        Future<Integer> f2 = pool.submit(() -> {
            startLatch.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(post("/api/v1/tenders/{tenderId}/resolution/resolve", tenderId))
                    .andReturn().getResponse().getStatus();
        });
        startLatch.countDown();

        assertThat(f1.get(15, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(f2.get(15, TimeUnit.SECONDS)).isEqualTo(200);
        pool.shutdown();

        assertThat(corrigendumRepository.findByTenderIdWithDocumentOrderBySequenceOrderAsc(tenderId)).hasSize(1);
    }

    private UUID createTender(String ref, String title) throws Exception {
        String req = """
                {
                  "tender_reference_number": "%s",
                  "title": "%s",
                  "issuing_authority": "Water Resources Authority"
                }
                """.formatted(ref, title);
        MvcResult result = mockMvc.perform(post("/api/v1/tenders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(req))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString()).get("tender_id").asText());
    }

    private void uploadPdf(UUID tenderId, String filename, byte[] bytes) throws Exception {
        MockMultipartFile file = new MockMultipartFile("files", filename, "application/pdf", bytes);
        mockMvc.perform(multipart("/api/v1/tenders/{tenderId}/documents", tenderId).file(file))
                .andExpect(status().isOk());
    }

    private JsonNode findPumpByTag(JsonNode pumps, String tag) {
        for (JsonNode p : pumps) {
            if (p.hasNonNull("pump_tag") && tag.equals(p.get("pump_tag").asText())) {
                return p;
            }
        }
        return null;
    }

    private JsonNode findParamByName(JsonNode params, String name) {
        for (JsonNode param : params) {
            if (name.equals(param.get("parameter_name").asText())) {
                return param;
            }
        }
        return null;
    }

    private byte[] buildSpecPdf() throws IOException {
        return createPdfLines(
                "TECHNICAL SPECIFICATION",
                "1.1 Raw Water Pump (PMP-101)",
                "Quantity: 2W + 1S",
                "Flow Rate: 100 m3/h",
                "Total Dynamic Head: 40 m",
                "Motor Power: 30 kW",
                "1.2 Clear Water Pump (PMP-201)",
                "Quantity: 1W + 1S",
                "Flow Rate: 80 m3/h",
                "Total Dynamic Head: 25 m"
        );
    }

    private byte[] buildCorrigendum1Pdf() throws IOException {
        return createPdfLines(
                "CORRIGENDUM No. 1",
                "Dated: 2026-02-05",
                "For PMP-101, Flow Rate revised from 100 m3/h to 125 m3/h.",
                "Quantity of PMP-101 revised from 2W + 1S to 3W + 1S."
        );
    }

    private byte[] buildCorrigendum2Pdf() throws IOException {
        return createPdfLines(
                "CORRIGENDUM No. 2",
                "Dated: 2026-02-15",
                "For PMP-101, Flow Rate shall be read as 150 m3/h.",
                "For HVAC Chiller Pump (CHP-99), Head revised to 32 m."
        );
    }

    private byte[] buildClarificationPdf() throws IOException {
        return createPdfLines(
                "PRE-BID CLARIFICATION No. 3",
                "Dated: 2026-02-20",
                "Clarification: For PMP-101 Total Dynamic Head is measured at discharge flange."
        );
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
                    cs.setFont(font, 11);
                    cs.newLineAtOffset(50, y);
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

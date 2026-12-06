package com.analyzertensor.tis.orchestration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.ingestion.TestFileFixtures;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.repository.ExtractedContentRepository;
import com.analyzertensor.tis.persistence.repository.SourceReferenceRepository;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.analyzertensor.tis.processing.ocr.OcrEngine;
import com.analyzertensor.tis.processing.ocr.OcrRecognitionResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * End-to-end tests covering ingestion -> document processing -> source-traceable persistence ->
 * duplicate processing prevention -> partial document failure isolation.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TenderProcessingPipelineIntegrationTest {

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
    private ExtractedContentRepository extractedContentRepository;

    @Autowired
    private SourceReferenceRepository sourceReferenceRepository;

    @MockitoBean
    private OcrEngine ocrEngine;

    @BeforeEach
    void cleanUp() throws IOException {
        extractedContentRepository.deleteAll();
        sourceReferenceRepository.deleteAll();
        tenderDocumentRepository.deleteAll();
        tenderRepository.deleteAll();
        try (Stream<Path> paths = Files.walk(tempStorageDir)) {
            paths.filter(p -> !p.equals(tempStorageDir))
                    .sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                        }
                    });
        }
        when(ocrEngine.isAvailable()).thenReturn(true);
        when(ocrEngine.recognize(any(), any())).thenReturn(
                OcrRecognitionResult.success("OCR extracted tender clause text", new BigDecimal("0.9200")));
    }

    @Test
    void processesMixedTenderPackPreservesSourceReferencesAndPreventsDuplicateReprocessing() throws Exception {
        UUID tenderId = createTender("Phase 3 End-to-End Pack");

        MockMultipartFile pdf = new MockMultipartFile(
                "files", "tech_specs.pdf", "application/pdf", TestFileFixtures.multiPageDigitalPdfWithTable());
        MockMultipartFile xlsx = new MockMultipartFile(
                "files", "schedule.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                TestFileFixtures.richMultiSheetXlsx());
        MockMultipartFile png = new MockMultipartFile(
                "files", "scan.png", "image/png", TestFileFixtures.validPng(0x112233));

        MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId)
                        .file(pdf)
                        .file(xlsx)
                        .file(png))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted_count").value(3))
                .andReturn();

        JsonNode uploadJson = objectMapper.readTree(uploadResult.getResponse().getContentAsString());
        UUID pdfId = UUID.fromString(uploadJson.get("documents").get(0).get("document_id").asText());
        UUID xlsxId = UUID.fromString(uploadJson.get("documents").get(1).get("document_id").asText());

        // First processing run
        mockMvc.perform(post("/api/v1/tenders/{id}/process", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.processed_documents").value(3))
                .andExpect(jsonPath("$.failed_documents").value(0))
                .andExpect(jsonPath("$.total_segments_extracted").isNumber());

        long initialContentCount = extractedContentRepository.count();
        long initialSourceRefCount = sourceReferenceRepository.count();
        assertThat(initialContentCount).isGreaterThan(0);
        assertThat(initialSourceRefCount).isEqualTo(initialContentCount);

        // Verify source reference preservation via API
        mockMvc.perform(get("/api/v1/tenders/{id}/documents/{docId}/contents", tenderId, pdfId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source_reference.page_number").value(1));

        mockMvc.perform(get("/api/v1/tenders/{id}/documents/{docId}/contents", tenderId, xlsxId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source_reference.sheet_name").value("Schedule"))
                .andExpect(jsonPath("$[0].source_reference.cell_coordinate").isNotEmpty());

        // Duplicate reprocessing attempt must skip already-processed documents and create zero extra rows
        mockMvc.perform(post("/api/v1/tenders/{id}/process", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processed_documents").value(0))
                .andExpect(jsonPath("$.skipped_documents").value(3))
                .andExpect(jsonPath("$.total_segments_extracted").value(0));

        assertThat(extractedContentRepository.count()).isEqualTo(initialContentCount);
        assertThat(sourceReferenceRepository.count()).isEqualTo(initialSourceRefCount);
    }

    @Test
    void handlesPartialDocumentFailureWhenOnePdfIsEncryptedAndOthersAreValid() throws Exception {
        UUID tenderId = createTender("Partial Failure Pack");

        MockMultipartFile validPdf = new MockMultipartFile(
                "files", "valid.pdf", "application/pdf", TestFileFixtures.validPdf("Valid"));
        MockMultipartFile encryptedPdf = new MockMultipartFile(
                "files", "locked.pdf", "application/pdf", TestFileFixtures.encryptedPdf());

        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId)
                        .file(validPdf)
                        .file(encryptedPdf))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted_count").value(2));

        mockMvc.perform(post("/api/v1/tenders/{id}/process", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(TenderStatus.COMPLETED_WITH_WARNINGS.name()))
                .andExpect(jsonPath("$.processed_documents").value(1))
                .andExpect(jsonPath("$.failed_documents").value(1));

        List<TenderDocumentEntity> docs = tenderDocumentRepository.findByTenderIdOrderByUploadedAtAsc(tenderId);
        assertThat(docs).anyMatch(d -> d.getOriginalFilename().equals("valid.pdf")
                && d.getProcessingStatus() == DocumentProcessingStatus.PROCESSED);
        assertThat(docs).anyMatch(d -> d.getOriginalFilename().equals("locked.pdf")
                && d.getProcessingStatus() == DocumentProcessingStatus.FAILED
                && d.getProcessingError() != null);

        TenderDocumentEntity validDoc = docs.stream()
                .filter(d -> d.getOriginalFilename().equals("valid.pdf"))
                .findFirst()
                .orElseThrow();
        List<ExtractedContentEntity> validContents = extractedContentRepository
                .findByDocumentIdWithSourceOrderBySequenceOrderAsc(validDoc.getId());
        assertThat(validContents).isNotEmpty();
    }

    private UUID createTender(String title) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/tenders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return UUID.fromString(json.get("tender_id").asText());
    }
}

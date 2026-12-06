package com.analyzertensor.tis.api.tender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.ingestion.TestFileFixtures;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * End-to-end integration tests for tender creation, multi-document upload, validation,
 * deduplication, metadata persistence, and partial-failure isolation.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TenderIngestionIntegrationTest {

    @TempDir
    static Path tempStorageDir;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("tis.storage.local.base-path", () -> tempStorageDir.toString());
        registry.add("tis.ingestion.max-file-size-bytes", () -> "16384");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TenderRepository tenderRepository;

    @Autowired
    private TenderDocumentRepository tenderDocumentRepository;

    @BeforeEach
    void cleanDatabaseAndStorage() throws IOException {
        tenderDocumentRepository.deleteAll();
        tenderRepository.deleteAll();
        try (Stream<Path> paths = Files.walk(tempStorageDir)) {
            paths.filter(p -> !p.equals(tempStorageDir))
                    .sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                        }
                    });
        }
    }

    @Test
    void createsTenderAndRetrievesMetadata() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/v1/tenders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Water Pumping Station Pack",
                                  "tender_reference_number": "TEN-2026-01",
                                  "issuing_authority": "Municipal Engineering Dept"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tender_id").isNotEmpty())
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.title").value("Water Pumping Station Pack"))
                .andReturn();

        UUID tenderId = extractTenderId(createResult);

        mockMvc.perform(get("/api/v1/tenders/" + tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tender_id").value(tenderId.toString()))
                .andExpect(jsonPath("$.document_count").value(0));

        mockMvc.perform(get("/api/v1/tenders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1));

        mockMvc.perform(get("/api/v1/tenders/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENDER_NOT_FOUND"));
    }

    @Test
    void uploadsSinglePdfAndAllSupportedFormatsWithoutLeakingStoragePaths() throws Exception {
        UUID tenderId = createTender("Multi-format Pack");

        MockMultipartFile pdf = new MockMultipartFile(
                "files", "specs.pdf", "application/pdf", TestFileFixtures.validPdf("Pump Spec"));
        MockMultipartFile xlsx = new MockMultipartFile(
                "files", "boq.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                TestFileFixtures.validXlsx("BOQ Sheet"));
        MockMultipartFile xls = new MockMultipartFile(
                "files", "schedule.xls", "application/vnd.ms-excel", TestFileFixtures.validXls("Legacy"));
        MockMultipartFile png = new MockMultipartFile(
                "files", "drawing.png", "image/png", TestFileFixtures.validPng(0x102030));
        MockMultipartFile jpg = new MockMultipartFile(
                "files", "site_photo.jpg", "image/jpeg", TestFileFixtures.validJpg(0x405060));

        MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId)
                        .file(pdf)
                        .file(xlsx)
                        .file(xls)
                        .file(png)
                        .file(jpg))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted_count").value(5))
                .andExpect(jsonPath("$.duplicate_count").value(0))
                .andExpect(jsonPath("$.rejected_count").value(0))
                .andExpect(jsonPath("$.documents.length()").value(5))
                .andReturn();

        String uploadBody = uploadResult.getResponse().getContentAsString();
        assertThat(uploadBody).doesNotContain("storage_key");
        assertThat(uploadBody).doesNotContain(tempStorageDir.toString());

        TenderEntity updatedTender = tenderRepository.findById(tenderId).orElseThrow();
        assertThat(updatedTender.getStatus()).isEqualTo(TenderStatus.INGESTED);

        List<TenderDocumentEntity> persisted = tenderDocumentRepository.findByTenderIdOrderByUploadedAtAsc(tenderId);
        assertThat(persisted).hasSize(5);
        assertThat(persisted).allSatisfy(doc -> {
            assertThat(doc.getIngestionStatus()).isEqualTo(IngestionStatus.INGESTED);
            assertThat(doc.getSha256Checksum()).hasSize(64);
            assertThat(doc.getStorageKey()).startsWith(tenderId + "/");
            assertThat(Files.exists(tempStorageDir.resolve(doc.getStorageKey()))).isTrue();
        });

        MvcResult listResult = mockMvc.perform(get("/api/v1/tenders/{id}/documents", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andReturn();
        assertThat(listResult.getResponse().getContentAsString()).doesNotContain("storage_key");
        assertThat(listResult.getResponse().getContentAsString()).doesNotContain(tempStorageDir.toString());
    }

    @Test
    void detectsDuplicatesWithinSameTenderButAllowsAcrossDifferentTenders() throws Exception {
        UUID tenderA = createTender("Tender A");
        UUID tenderB = createTender("Tender B");
        byte[] pdfBytes = TestFileFixtures.validPdf("Shared Spec");

        MockMultipartFile first = new MockMultipartFile("files", "spec.pdf", "application/pdf", pdfBytes);
        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderA).file(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted_count").value(1));

        MockMultipartFile duplicate = new MockMultipartFile("files", "spec_copy.pdf", "application/pdf", pdfBytes);
        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderA).file(duplicate))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.accepted_count").value(0))
                .andExpect(jsonPath("$.duplicate_count").value(1))
                .andExpect(jsonPath("$.documents[0].ingestion_status").value("DUPLICATE_SKIPPED"))
                .andExpect(jsonPath("$.documents[0].duplicate_of_document_id").isNotEmpty());

        assertThat(countFilesInStorage()).isEqualTo(1);

        MockMultipartFile otherTenderCopy = new MockMultipartFile("files", "spec.pdf", "application/pdf", pdfBytes);
        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderB).file(otherTenderCopy))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted_count").value(1));

        assertThat(countFilesInStorage()).isEqualTo(2);
    }

    @Test
    void rejectsUnsupportedEmptyCorruptOversizedAndSpoofedUploads() throws Exception {
        UUID tenderId = createTender("Validation Pack");

        MockMultipartFile unsupported = new MockMultipartFile(
                "files", "notes.txt", "text/plain", "hello".getBytes());
        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId).file(unsupported))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.rejected_count").value(1))
                .andExpect(jsonPath("$.documents[0].ingestion_status").value("UNSUPPORTED"));

        MockMultipartFile empty = new MockMultipartFile(
                "files", "empty.pdf", "application/pdf", new byte[0]);
        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId).file(empty))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.documents[0].ingestion_status").value("FAILED"));

        MockMultipartFile corrupt = new MockMultipartFile(
                "files", "corrupt.pdf", "application/pdf", TestFileFixtures.corruptPdf());
        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId).file(corrupt))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.documents[0].ingestion_status").value("FAILED"));

        byte[] oversizedPdf = new byte[16_500];
        System.arraycopy(TestFileFixtures.validPdf("Large"), 0, oversizedPdf, 0, 20);
        MockMultipartFile oversized = new MockMultipartFile(
                "files", "huge.pdf", "application/pdf", oversizedPdf);
        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId).file(oversized))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.documents[0].ingestion_status").value("FAILED"));

        MockMultipartFile spoofed = new MockMultipartFile(
                "files", "spoofed.pdf", "application/pdf", TestFileFixtures.validPng(0xABCDEF));
        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId).file(spoofed))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.documents[0].ingestion_status").value("FAILED"));

        assertThat(countFilesInStorage()).isZero();
    }

    @Test
    void handlesPartialBatchFailuresWithoutLosingValidDocuments() throws Exception {
        UUID tenderId = createTender("Partial Batch Pack");
        byte[] validPdf = TestFileFixtures.validPdf("Valid Doc");

        MockMultipartFile f1 = new MockMultipartFile("files", "valid.pdf", "application/pdf", validPdf);
        MockMultipartFile f2 = new MockMultipartFile("files", "duplicate_in_batch.pdf", "application/pdf", validPdf);
        MockMultipartFile f3 = new MockMultipartFile("files", "unsupported.docx", "application/octet-stream", new byte[]{1, 2});
        MockMultipartFile f4 = new MockMultipartFile("files", "broken.png", "image/png", TestFileFixtures.corruptPng());
        MockMultipartFile f5 = new MockMultipartFile("files", "valid2.png", "image/png", TestFileFixtures.validPng(0x111111));

        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId)
                        .file(f1)
                        .file(f2)
                        .file(f3)
                        .file(f4)
                        .file(f5))
                .andExpect(status().isMultiStatus())
                .andExpect(jsonPath("$.accepted_count").value(2))
                .andExpect(jsonPath("$.duplicate_count").value(1))
                .andExpect(jsonPath("$.rejected_count").value(2))
                .andExpect(jsonPath("$.documents.length()").value(5));

        assertThat(tenderDocumentRepository.countByTenderIdAndIngestionStatus(tenderId, IngestionStatus.INGESTED))
                .isEqualTo(2);
        assertThat(countFilesInStorage()).isEqualTo(2);
    }

    private UUID createTender(String title) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/tenders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return extractTenderId(result);
    }

    private UUID extractTenderId(MvcResult result) throws Exception {
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return UUID.fromString(json.get("tender_id").asText());
    }

    private long countFilesInStorage() throws IOException {
        try (Stream<Path> walk = Files.walk(tempStorageDir)) {
            return walk.filter(Files::isRegularFile).count();
        }
    }
}

package com.analyzertensor.tis.api.pump;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.ingestion.TestFileFixtures;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.repository.ExtractedContentRepository;
import com.analyzertensor.tis.persistence.repository.ExtractedValueRepository;
import com.analyzertensor.tis.persistence.repository.PumpParameterRepository;
import com.analyzertensor.tis.persistence.repository.PumpRequirementRepository;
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
 * End-to-end integration tests verifying ingestion -> document processing -> pump extraction ->
 * source-reference traceability -> idempotency -> empty-content handling.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PumpExtractionIntegrationTest {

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

    @Autowired
    private PumpRequirementRepository pumpRequirementRepository;

    @Autowired
    private PumpParameterRepository pumpParameterRepository;

    @Autowired
    private ExtractedValueRepository extractedValueRepository;

    @Autowired
    private ValidationWarningRepository validationWarningRepository;

    @BeforeEach
    void cleanUp() throws IOException {
        validationWarningRepository.deleteAll();
        pumpParameterRepository.deleteAll();
        extractedValueRepository.deleteAll();
        pumpRequirementRepository.deleteAll();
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
    }

    @Test
    void extractsPumpsFromProcessedPdfAndExcelWithFullTraceabilityAndIdempotency() throws Exception {
        UUID tenderId = createTender("Pump Integration Pack");

        MockMultipartFile pdfFile = new MockMultipartFile(
                "files", "pump_specs.pdf", "application/pdf", buildPumpSpecPdf());
        MockMultipartFile xlsxFile = new MockMultipartFile(
                "files", "equipment_schedule.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                buildPumpScheduleXlsx());

        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId)
                        .file(pdfFile)
                        .file(xlsxFile))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/tenders/{id}/process", tenderId))
                .andExpect(status().isOk());

        // First extraction run
        MvcResult extractResult = mockMvc.perform(post("/api/v1/tenders/{id}/pumps/extract", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pump_count").value(2))
                .andExpect(jsonPath("$.total_pump_units").value(5))
                .andExpect(jsonPath("$.pump_requirements[0].primary_source.document_name").isNotEmpty())
                .andReturn();

        JsonNode extractJson = objectMapper.readTree(extractResult.getResponse().getContentAsString());
        assertThat(extractJson.get("pump_requirements")).hasSize(2);

        long pumpCountAfterFirst = pumpRequirementRepository.count();
        long paramCountAfterFirst = pumpParameterRepository.count();
        long valueCountAfterFirst = extractedValueRepository.count();
        long warningCountAfterFirst = validationWarningRepository.count();

        // Verify persisted traceability links
        List<PumpRequirementEntity> persistedPumps = pumpRequirementRepository
                .findByTenderIdWithSourceOrderByPumpCodeAsc(tenderId);
        assertThat(persistedPumps).allSatisfy(p -> assertThat(p.getPrimarySourceReference()).isNotNull());

        List<ExtractedValueEntity> persistedValues = extractedValueRepository.findAll();
        assertThat(persistedValues).isNotEmpty();
        assertThat(persistedValues).allSatisfy(ev -> {
            assertThat(ev.getRawValue()).isNotBlank();
            assertThat(ev.getSourceReference()).isNotNull();
        });

        // Second extraction run must be idempotent (zero duplicate rows)
        mockMvc.perform(post("/api/v1/tenders/{id}/pumps/extract", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pump_count").value(2));

        assertThat(pumpRequirementRepository.count()).isEqualTo(pumpCountAfterFirst);
        assertThat(pumpParameterRepository.count()).isEqualTo(paramCountAfterFirst);
        assertThat(extractedValueRepository.count()).isEqualTo(valueCountAfterFirst);
        assertThat(validationWarningRepository.count()).isEqualTo(warningCountAfterFirst);

        // Query with category filter
        mockMvc.perform(get("/api/v1/tenders/{id}/pumps", tenderId).param("category", "CENTRIFUGAL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pump_count").value(1))
                .andExpect(jsonPath("$.pump_requirements[0].pump_tag").value("PMP-101"));
    }

    @Test
    void handlesEmptyOrUnusableProcessedContentWithoutFabricatingPumps() throws Exception {
        UUID tenderId = createTender("Empty Content Pack");

        // Upload an empty Excel workbook
        byte[] emptyWorkbook;
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.createSheet("Blank");
            wb.write(out);
            emptyWorkbook = out.toByteArray();
        }
        MockMultipartFile emptyXlsx = new MockMultipartFile(
                "files", "empty_sheet.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                emptyWorkbook);

        mockMvc.perform(multipart("/api/v1/tenders/{id}/documents", tenderId).file(emptyXlsx))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/tenders/{id}/process", tenderId))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/tenders/{id}/pumps/extract", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pump_count").value(0))
                .andExpect(jsonPath("$.total_pump_units").value(0))
                .andExpect(jsonPath("$.validation_warnings[0].warning_type")
                        .value(WarningType.NO_USABLE_CONTENT.name()));

        // Also ensure PDF fixture helper remains covered
        assertThat(TestFileFixtures.validPdf("Smoke")).isNotEmpty();
    }

    private UUID createTender(String title) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/tenders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString())
                .get("tender_id").asText());
    }

    private byte[] buildPumpSpecPdf() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                writeLine(cs, bold, 13, 50, 760, "2.1 Centrifugal Transfer Pump (PMP-101)");
                writeLine(cs, regular, 11, 50, 735, "Supply and installation of 2W + 1S Horizontal Split Case Centrifugal Pumps.");
                writeLine(cs, regular, 11, 50, 715, "Flow Rate: 250 m3/h");
                writeLine(cs, regular, 11, 50, 698, "Total Dynamic Head: 40 m");
                writeLine(cs, regular, 11, 50, 681, "Motor Rating: 45 kW");
                writeLine(cs, regular, 11, 50, 664, "Impeller Material: CF8M");
                writeLine(cs, regular, 11, 50, 647, "Witness testing at works shall be performed before dispatch.");
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private byte[] buildPumpScheduleXlsx() throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Pump_BOQ");
            Row h = sheet.createRow(0);
            h.createCell(0).setCellValue("Tag No");
            h.createCell(1).setCellValue("Equipment Description");
            h.createCell(2).setCellValue("Qty");
            h.createCell(3).setCellValue("Capacity");
            h.createCell(4).setCellValue("TDH");
            h.createCell(5).setCellValue("Motor Power");

            Row r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("PMP-201");
            r1.createCell(1).setCellValue("Submersible Dewatering Pump");
            r1.createCell(2).setCellValue("1 Working + 1 Standby");
            r1.createCell(3).setCellValue("80 m3/h");
            r1.createCell(4).setCellValue("18 m");
            r1.createCell(5).setCellValue("11 kW");

            Row r2 = sheet.createRow(2);
            r2.createCell(0).setCellValue("VLV-301");
            r2.createCell(1).setCellValue("Gate Valve DN200");
            r2.createCell(2).setCellValue("4 Nos.");
            r2.createCell(3).setCellValue("-");
            r2.createCell(4).setCellValue("-");
            r2.createCell(5).setCellValue("-");

            wb.write(out);
            return out.toByteArray();
        }
    }

    private void writeLine(PDPageContentStream cs, PDType1Font font, float size, float x, float y, String text)
            throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(text);
        cs.endText();
    }
}

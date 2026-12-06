package com.analyzertensor.tis.processing.excel;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.ingestion.TestFileFixtures;
import com.analyzertensor.tis.ingestion.config.StorageProperties;
import com.analyzertensor.tis.ingestion.storage.LocalFileStorageService;
import com.analyzertensor.tis.processing.model.DocumentProcessingRequest;
import com.analyzertensor.tis.processing.model.DocumentProcessingResult;
import com.analyzertensor.tis.processing.model.NormalizedContentSegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExcelDocumentProcessorTest {

    @TempDir
    Path tempDir;

    private LocalFileStorageService storageService;
    private ExcelDocumentProcessor processor;

    @BeforeEach
    void setUp() {
        StorageProperties storageProps = new StorageProperties();
        storageProps.setBasePath(tempDir.toString());
        storageService = new LocalFileStorageService(storageProps);
        processor = new ExcelDocumentProcessor(storageService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void extractsMultiSheetXlsxWithMergedCellsFormulasDatesAndEmptySheet() throws Exception {
        DocumentProcessingRequest req = store("schedule.xlsx", "xlsx", TestFileFixtures.richMultiSheetXlsx());
        DocumentProcessingResult result = processor.process(req);

        assertThat(result.status()).isEqualTo(DocumentProcessingStatus.PROCESSED);
        assertThat(result.pageCount()).isEqualTo(3);

        NormalizedContentSegment mergedHeader = result.segments().stream()
                .filter(s -> "Schedule".equals(s.worksheetName()) && Integer.valueOf(1).equals(s.rowIndex()))
                .findFirst()
                .orElseThrow();
        assertThat(mergedHeader.extractedText()).contains("Equipment Schedule");
        List<Map<String, Object>> headerCells = (List<Map<String, Object>>) mergedHeader.structuredPayload().get("cells");
        assertThat(headerCells.get(0).get("merged_range")).isEqualTo("A1:D1");

        NormalizedContentSegment formulaAndDateRow = result.segments().stream()
                .filter(s -> "Schedule".equals(s.worksheetName()) && Integer.valueOf(3).equals(s.rowIndex()))
                .findFirst()
                .orElseThrow();
        assertThat(formulaAndDateRow.extractedText()).contains("Centrifugal Unit");
        assertThat(formulaAndDateRow.extractedText()).contains("136.5");
        assertThat(formulaAndDateRow.cellCoordinate()).isEqualTo("A3:E3");

        List<Map<String, Object>> dataCells = (List<Map<String, Object>>) formulaAndDateRow.structuredPayload().get("cells");
        assertThat(dataCells.get(3).get("formula")).isEqualTo("=B3*C3");
        assertThat(dataCells.get(3).get("numeric_value")).isEqualTo("136.5");
        assertThat(dataCells.get(4).get("cell_type")).isEqualTo("DATE");
        assertThat(dataCells.get(4).get("iso_date").toString()).startsWith("2026-12-31");

        assertThat(result.segments()).anyMatch(s ->
                "EmptySheet".equals(s.worksheetName())
                        && s.contentType() == ContentKind.EMPTY_WORKSHEET
                        && s.processingStatus() == SegmentProcessingStatus.EMPTY);

        assertThat(result.segments()).anyMatch(s ->
                "Commercial".equals(s.worksheetName())
                        && s.extractedText().contains("Bid Validity Days")
                        && s.extractedText().contains("180"));
    }

    @Test
    void extractsLegacyXlsWorkbook() throws Exception {
        DocumentProcessingRequest req = store("legacy.xls", "xls", TestFileFixtures.richXls());
        DocumentProcessingResult result = processor.process(req);

        assertThat(result.status()).isEqualTo(DocumentProcessingStatus.PROCESSED);
        assertThat(result.pageCount()).isEqualTo(3);
        assertThat(result.segments()).anyMatch(s ->
                "Schedule".equals(s.worksheetName()) && s.extractedText().contains("136.5"));
    }

    @Test
    void handlesCorruptWorkbookGracefully() {
        DocumentProcessingRequest req = store(
                "corrupt.xlsx",
                "xlsx",
                "not-a-valid-excel-workbook".getBytes(StandardCharsets.UTF_8));
        DocumentProcessingResult result = processor.process(req);

        assertThat(result.status()).isEqualTo(DocumentProcessingStatus.FAILED);
        assertThat(result.errorSummary()).containsIgnoringCase("Corrupt");
    }

    private DocumentProcessingRequest store(String name, String ext, byte[] bytes) {
        UUID tenderId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();
        String key = storageService.store(tenderId, docId, ext, bytes);
        return new DocumentProcessingRequest(tenderId, docId, name, ext, key);
    }
}

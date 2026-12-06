package com.analyzertensor.tis.processing.excel;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.ingestion.storage.FileStorageService;
import com.analyzertensor.tis.processing.DocumentProcessor;
import com.analyzertensor.tis.processing.model.DocumentProcessingRequest;
import com.analyzertensor.tis.processing.model.DocumentProcessingResult;
import com.analyzertensor.tis.processing.model.NormalizedContentSegment;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.CellValue;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Extracts structured row and cell data from XLSX and XLS workbooks using Apache POI,
 * preserving worksheet names, coordinates, merged regions, formulas, and cached values.
 */
@Component
public class ExcelDocumentProcessor implements DocumentProcessor {

    private static final Logger log = LoggerFactory.getLogger(ExcelDocumentProcessor.class);
    private static final Set<String> SUPPORTED_EXTENSIONS = Set.of("xlsx", "xls");

    private final FileStorageService fileStorageService;

    public ExcelDocumentProcessor(FileStorageService fileStorageService) {
        this.fileStorageService = fileStorageService;
    }

    @Override
    public boolean supports(String fileExtension) {
        return fileExtension != null && SUPPORTED_EXTENSIONS.contains(fileExtension.toLowerCase(Locale.ROOT));
    }

    @Override
    public DocumentProcessingResult process(DocumentProcessingRequest request) {
        try (InputStream in = fileStorageService.openStream(request.storageKey());
             Workbook workbook = WorkbookFactory.create(in)) {

            int sheetCount = workbook.getNumberOfSheets();
            if (sheetCount == 0) {
                return DocumentProcessingResult.failed(
                        request.tenderId(),
                        request.documentId(),
                        0,
                        "Excel workbook contains zero worksheets."
                );
            }

            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            List<NormalizedContentSegment> segments = new ArrayList<>();

            for (int sheetIdx = 0; sheetIdx < sheetCount; sheetIdx++) {
                Sheet sheet = workbook.getSheetAt(sheetIdx);
                segments.addAll(extractSheet(request, sheet, evaluator, formatter));
            }

            return new DocumentProcessingResult(
                    request.tenderId(),
                    request.documentId(),
                    DocumentProcessingStatus.PROCESSED,
                    sheetCount,
                    segments,
                    null
            );
        } catch (IOException | RuntimeException ex) {
            log.warn("Failed to process Excel workbook {}: {}", request.documentId(), ex.getMessage());
            return DocumentProcessingResult.failed(
                    request.tenderId(),
                    request.documentId(),
                    null,
                    "Corrupt or unreadable Excel workbook: " + ex.getMessage()
            );
        }
    }

    private List<NormalizedContentSegment> extractSheet(
            DocumentProcessingRequest request,
            Sheet sheet,
            FormulaEvaluator evaluator,
            DataFormatter formatter) {
        String sheetName = sheet.getSheetName();
        List<CellRangeAddress> mergedRegions = sheet.getMergedRegions();
        List<NormalizedContentSegment> sheetSegments = new ArrayList<>();

        int firstRow = sheet.getFirstRowNum();
        int lastRow = sheet.getLastRowNum();

        for (int r = firstRow; r <= lastRow; r++) {
            Row row = sheet.getRow(r);
            if (row == null || row.getLastCellNum() <= 0) {
                continue;
            }

            List<Map<String, Object>> cellPayloads = new ArrayList<>();
            List<String> nonEmptyTexts = new ArrayList<>();
            String firstCoordinate = null;
            String lastCoordinate = null;
            Integer firstNonEmptyCol = null;

            short lastCellNum = row.getLastCellNum();
            for (int c = 0; c < lastCellNum; c++) {
                Cell cell = row.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                CellRangeAddress mergedRegion = findMergedRegion(mergedRegions, r, c);
                String coordinate = CellReference.convertNumToColString(c) + (r + 1);

                Map<String, Object> cellData = extractCell(cell, coordinate, c + 1, mergedRegion, r, c, evaluator, formatter);
                String displayValue = (String) cellData.get("display_value");

                boolean hasValue = displayValue != null && !displayValue.isBlank();
                if (hasValue || mergedRegion != null) {
                    cellPayloads.add(cellData);
                }
                if (hasValue) {
                    nonEmptyTexts.add(displayValue);
                    if (firstCoordinate == null) {
                        firstCoordinate = coordinate;
                        firstNonEmptyCol = c + 1;
                    }
                    lastCoordinate = coordinate;
                }
            }

            if (nonEmptyTexts.isEmpty()) {
                continue;
            }

            String rowRange = firstCoordinate.equals(lastCoordinate)
                    ? firstCoordinate
                    : firstCoordinate + ":" + lastCoordinate;
            String rowText = String.join(" | ", nonEmptyTexts);

            Map<String, Object> rowPayload = new LinkedHashMap<>();
            rowPayload.put("sheet_name", sheetName);
            rowPayload.put("row_index", r + 1);
            rowPayload.put("cell_range", rowRange);
            rowPayload.put("cells", cellPayloads);

            sheetSegments.add(new NormalizedContentSegment(
                    request.tenderId(),
                    request.documentId(),
                    ContentKind.WORKSHEET_ROW,
                    SourceType.WORKSHEET_ROW,
                    rowText,
                    null,
                    sheetName,
                    null,
                    null,
                    r + 1,
                    firstNonEmptyCol,
                    rowRange,
                    ExtractionMethod.POI_EXCEL,
                    SegmentProcessingStatus.EXTRACTED,
                    null,
                    rowPayload,
                    truncate(sheetName + "!" + rowRange + ": " + rowText, 300)
            ));
        }

        if (sheetSegments.isEmpty()) {
            Map<String, Object> emptySheetPayload = new LinkedHashMap<>();
            emptySheetPayload.put("sheet_name", sheetName);
            emptySheetPayload.put("empty", true);

            sheetSegments.add(new NormalizedContentSegment(
                    request.tenderId(),
                    request.documentId(),
                    ContentKind.EMPTY_WORKSHEET,
                    SourceType.WORKSHEET_ROW,
                    "",
                    null,
                    sheetName,
                    null,
                    null,
                    null,
                    null,
                    null,
                    ExtractionMethod.POI_EXCEL,
                    SegmentProcessingStatus.EMPTY,
                    null,
                    emptySheetPayload,
                    "Empty worksheet: " + sheetName
            ));
        }

        return sheetSegments;
    }

    private Map<String, Object> extractCell(
            Cell cell,
            String coordinate,
            int oneBasedColumn,
            CellRangeAddress mergedRegion,
            int rowIdx,
            int colIdx,
            FormulaEvaluator evaluator,
            DataFormatter formatter) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("cell_coordinate", coordinate);
        data.put("column_index", oneBasedColumn);

        if (mergedRegion != null) {
            data.put("merged_range", mergedRegion.formatAsString());
            data.put("is_merged_anchor", mergedRegion.getFirstRow() == rowIdx && mergedRegion.getFirstColumn() == colIdx);
        }

        if (cell == null) {
            data.put("cell_type", "BLANK");
            data.put("display_value", "");
            return data;
        }

        CellType cellType = cell.getCellType();
        if (cellType == CellType.FORMULA) {
            data.put("cell_type", "FORMULA");
            data.put("formula", "=" + cell.getCellFormula());
            populateFormulaValue(cell, evaluator, formatter, data);
        } else {
            populateNonFormulaCell(cell, cellType, formatter, data);
        }

        return data;
    }

    private void populateFormulaValue(
            Cell cell,
            FormulaEvaluator evaluator,
            DataFormatter formatter,
            Map<String, Object> data) {
        try {
            CellValue evaluated = evaluator.evaluate(cell);
            if (evaluated == null) {
                data.put("display_value", "");
                return;
            }
            switch (evaluated.getCellType()) {
                case NUMERIC -> {
                    if (DateUtil.isCellDateFormatted(cell)) {
                        LocalDateTime dt = cell.getLocalDateTimeCellValue();
                        data.put("iso_date", dt != null ? dt.toString() : null);
                    } else {
                        data.put("numeric_value", BigDecimal.valueOf(evaluated.getNumberValue()).stripTrailingZeros().toPlainString());
                    }
                    data.put("evaluated_type", "NUMERIC");
                    data.put("display_value", formatter.formatCellValue(cell, evaluator).trim());
                }
                case STRING -> {
                    data.put("evaluated_type", "STRING");
                    data.put("display_value", evaluated.getStringValue() != null ? evaluated.getStringValue().trim() : "");
                }
                case BOOLEAN -> {
                    data.put("evaluated_type", "BOOLEAN");
                    data.put("display_value", Boolean.toString(evaluated.getBooleanValue()));
                }
                case ERROR -> {
                    data.put("evaluated_type", "ERROR");
                    data.put("display_value", FormulaError.forInt(evaluated.getErrorValue()).getString());
                }
                default -> data.put("display_value", "");
            }
        } catch (RuntimeException ex) {
            populateCachedFormulaFallback(cell, formatter, data);
        }
    }

    private void populateCachedFormulaFallback(Cell cell, DataFormatter formatter, Map<String, Object> data) {
        CellType cachedType = cell.getCachedFormulaResultType();
        data.put("evaluated_type", "CACHED_" + cachedType.name());
        switch (cachedType) {
            case NUMERIC -> {
                data.put("numeric_value", BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString());
                data.put("display_value", formatter.formatCellValue(cell).trim());
            }
            case STRING -> {
                String value = cell.getRichStringCellValue() != null ? cell.getRichStringCellValue().getString() : "";
                data.put("display_value", value.trim());
            }
            case BOOLEAN -> data.put("display_value", Boolean.toString(cell.getBooleanCellValue()));
            case ERROR -> data.put("display_value", FormulaError.forInt(cell.getErrorCellValue()).getString());
            default -> data.put("display_value", "");
        }
    }

    private void populateNonFormulaCell(
            Cell cell,
            CellType cellType,
            DataFormatter formatter,
            Map<String, Object> data) {
        switch (cellType) {
            case STRING -> {
                data.put("cell_type", "STRING");
                data.put("display_value", cell.getStringCellValue().trim());
            }
            case NUMERIC -> {
                if (DateUtil.isCellDateFormatted(cell)) {
                    data.put("cell_type", "DATE");
                    LocalDateTime dt = cell.getLocalDateTimeCellValue();
                    data.put("iso_date", dt != null ? dt.toString() : null);
                    data.put("display_value", formatter.formatCellValue(cell).trim());
                } else {
                    data.put("cell_type", "NUMERIC");
                    data.put("numeric_value", BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString());
                    data.put("display_value", formatter.formatCellValue(cell).trim());
                }
            }
            case BOOLEAN -> {
                data.put("cell_type", "BOOLEAN");
                data.put("display_value", Boolean.toString(cell.getBooleanCellValue()));
            }
            case ERROR -> {
                data.put("cell_type", "ERROR");
                data.put("display_value", FormulaError.forInt(cell.getErrorCellValue()).getString());
            }
            case BLANK -> {
                data.put("cell_type", "BLANK");
                data.put("display_value", "");
            }
            default -> {
                data.put("cell_type", cellType.name());
                data.put("display_value", formatter.formatCellValue(cell).trim());
            }
        }
    }

    private CellRangeAddress findMergedRegion(List<CellRangeAddress> mergedRegions, int row, int col) {
        for (CellRangeAddress region : mergedRegions) {
            if (region.isInRange(row, col)) {
                return region;
            }
        }
        return null;
    }

    private String truncate(String value, int maxLen) {
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }
}

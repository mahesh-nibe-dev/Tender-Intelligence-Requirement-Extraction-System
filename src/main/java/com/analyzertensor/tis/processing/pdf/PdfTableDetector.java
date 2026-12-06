package com.analyzertensor.tis.processing.pdf;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.processing.model.NormalizedContentSegment;
import com.analyzertensor.tis.processing.pdf.PositionalPdfTextExtractor.CellSpan;
import com.analyzertensor.tis.processing.pdf.PositionalPdfTextExtractor.LayoutLine;
import com.analyzertensor.tis.processing.pdf.PositionalPdfTextExtractor.PageLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Segments positional PDF page lines into headings, paragraphs, and multi-column tables
 * while preserving layout coordinates and page references.
 */
@Component
public class PdfTableDetector {

    private static final Pattern NUMBERED_HEADING = Pattern.compile("^(\\d+(\\.\\d+)*\\.?\\s+[A-Z].*|[A-Z][A-Z0-9\\s\\-/]{3,60})$");

    public List<NormalizedContentSegment> buildPageSegments(
            UUID tenderId,
            UUID documentId,
            PageLayout layout) {
        List<LayoutLine> lines = layout.lines();
        if (lines.isEmpty()) {
            return List.of();
        }

        List<NormalizedContentSegment> segments = new ArrayList<>();
        String currentSection = null;
        int tableCounter = 0;

        int i = 0;
        while (i < lines.size()) {
            if (isTableRowCandidate(lines.get(i))) {
                int j = i + 1;
                while (j < lines.size() && isTableRowCandidate(lines.get(j))) {
                    j++;
                }
                if (j - i >= 2) {
                    tableCounter++;
                    List<LayoutLine> tableLines = lines.subList(i, j);
                    segments.add(buildTableSegment(tenderId, documentId, layout, tableLines, tableCounter, currentSection));
                    i = j;
                    continue;
                }
            }

            LayoutLine line = lines.get(i);
            if (isHeadingLine(line)) {
                currentSection = truncate(line.fullText(), 256);
                segments.add(buildTextSegment(
                        tenderId,
                        documentId,
                        layout,
                        List.of(line),
                        ContentKind.HEADING,
                        currentSection
                ));
                i++;
                continue;
            }

            List<LayoutLine> paragraphLines = new ArrayList<>();
            paragraphLines.add(line);
            int j = i + 1;
            while (j < lines.size()
                    && !isHeadingLine(lines.get(j))
                    && !(isTableRowCandidate(lines.get(j)) && j + 1 < lines.size() && isTableRowCandidate(lines.get(j + 1)))) {
                float verticalGap = lines.get(j).y() - lines.get(j - 1).y();
                if (verticalGap > Math.max(lines.get(j - 1).maxFontSize() * 2.2f, 22.0f)) {
                    break;
                }
                paragraphLines.add(lines.get(j));
                j++;
            }
            segments.add(buildTextSegment(
                    tenderId,
                    documentId,
                    layout,
                    paragraphLines,
                    ContentKind.PARAGRAPH,
                    currentSection
            ));
            i = j;
        }
        return segments;
    }

    private boolean isTableRowCandidate(LayoutLine line) {
        return line.cells().size() >= 2;
    }

    private boolean isHeadingLine(LayoutLine line) {
        if (line.cells().size() > 1) {
            return false;
        }
        String text = line.fullText();
        if (text.length() < 3 || text.length() > 100) {
            return false;
        }
        return line.maxFontSize() >= 13.0f || NUMBERED_HEADING.matcher(text).matches();
    }

    private NormalizedContentSegment buildTableSegment(
            UUID tenderId,
            UUID documentId,
            PageLayout layout,
            List<LayoutLine> tableLines,
            int tableIndex,
            String sectionName) {
        List<List<String>> rows = new ArrayList<>(tableLines.size());
        StringBuilder flatText = new StringBuilder();
        int maxCols = 0;

        for (LayoutLine rowLine : tableLines) {
            List<String> rowCells = rowLine.cells().stream().map(CellSpan::text).toList();
            maxCols = Math.max(maxCols, rowCells.size());
            rows.add(rowCells);
            if (!flatText.isEmpty()) {
                flatText.append('\n');
            }
            flatText.append(String.join(" | ", rowCells));
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("page_width", layout.width());
        payload.put("page_height", layout.height());
        payload.put("y_min", tableLines.get(0).y());
        payload.put("y_max", tableLines.get(tableLines.size() - 1).y());
        payload.put("row_count", rows.size());
        payload.put("column_count", maxCols);
        payload.put("rows", rows);

        String text = flatText.toString();
        return new NormalizedContentSegment(
                tenderId,
                documentId,
                ContentKind.TABLE,
                SourceType.PDF_TABLE,
                text,
                layout.pageNumber(),
                null,
                sectionName,
                tableIndex,
                1,
                1,
                null,
                ExtractionMethod.PDFBOX_TABLE,
                SegmentProcessingStatus.EXTRACTED,
                null,
                payload,
                truncate(text, 300)
        );
    }

    private NormalizedContentSegment buildTextSegment(
            UUID tenderId,
            UUID documentId,
            PageLayout layout,
            List<LayoutLine> lines,
            ContentKind kind,
            String sectionName) {
        StringBuilder textBuilder = new StringBuilder();
        float minX = Float.MAX_VALUE;
        float maxX = 0f;
        for (LayoutLine line : lines) {
            if (!textBuilder.isEmpty()) {
                textBuilder.append('\n');
            }
            textBuilder.append(line.fullText());
            minX = Math.min(minX, line.minX());
            maxX = Math.max(maxX, line.maxX());
        }
        String text = textBuilder.toString();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("page_width", layout.width());
        payload.put("page_height", layout.height());
        payload.put("x_min", minX);
        payload.put("x_max", maxX);
        payload.put("y_min", lines.get(0).y());
        payload.put("y_max", lines.get(lines.size() - 1).y());
        payload.put("line_count", lines.size());

        return new NormalizedContentSegment(
                tenderId,
                documentId,
                kind,
                SourceType.PDF_TEXT,
                text,
                layout.pageNumber(),
                null,
                sectionName,
                null,
                null,
                null,
                null,
                ExtractionMethod.PDFBOX_TEXT,
                SegmentProcessingStatus.EXTRACTED,
                null,
                payload,
                truncate(text, 300)
        );
    }

    private String truncate(String value, int maxLen) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }
}

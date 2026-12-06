package com.analyzertensor.tis.processing.pdf;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * Extracts per-page digital text along with horizontal/vertical layout positions for table
 * and section detection.
 */
public class PositionalPdfTextExtractor extends PDFTextStripper {

    private final List<RawToken> tokens = new ArrayList<>();

    public PositionalPdfTextExtractor() throws IOException {
        setSortByPosition(true);
    }

    public PageLayout extractPage(PDDocument document, int pageNumber) throws IOException {
        tokens.clear();
        setStartPage(pageNumber);
        setEndPage(pageNumber);
        String rawText = getText(document);
        PDPage page = document.getPage(pageNumber - 1);
        float width = page.getMediaBox() != null ? page.getMediaBox().getWidth() : 0f;
        float height = page.getMediaBox() != null ? page.getMediaBox().getHeight() : 0f;

        List<LayoutLine> lines = assembleLines(tokens);
        int nonWhitespaceChars = countNonWhitespace(rawText);
        return new PageLayout(pageNumber, width, height, rawText.trim(), nonWhitespaceChars, lines);
    }

    @Override
    protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
        if (text != null && !text.isBlank() && textPositions != null && !textPositions.isEmpty()) {
            TextPosition first = textPositions.get(0);
            TextPosition last = textPositions.get(textPositions.size() - 1);
            float y = first.getYDirAdj();
            float xStart = first.getXDirAdj();
            float xEnd = last.getXDirAdj() + last.getWidthDirAdj();
            float fontSize = first.getFontSizeInPt() > 0 ? first.getFontSizeInPt() : 10f;
            tokens.add(new RawToken(y, xStart, xEnd, fontSize, text));
        }
        super.writeString(text, textPositions);
    }

    private List<LayoutLine> assembleLines(List<RawToken> rawTokens) {
        if (rawTokens.isEmpty()) {
            return List.of();
        }
        List<RawToken> sorted = new ArrayList<>(rawTokens);
        sorted.sort(Comparator.comparingDouble(RawToken::y).thenComparingDouble(RawToken::xStart));

        List<List<RawToken>> groupedRows = new ArrayList<>();
        List<RawToken> currentRow = new ArrayList<>();
        float currentY = sorted.get(0).y();

        for (RawToken token : sorted) {
            if (Math.abs(token.y() - currentY) <= 3.5f) {
                currentRow.add(token);
            } else {
                groupedRows.add(currentRow);
                currentRow = new ArrayList<>();
                currentRow.add(token);
                currentY = token.y();
            }
        }
        if (!currentRow.isEmpty()) {
            groupedRows.add(currentRow);
        }

        List<LayoutLine> lines = new ArrayList<>(groupedRows.size());
        for (List<RawToken> row : groupedRows) {
            row.sort(Comparator.comparingDouble(RawToken::xStart));
            List<CellSpan> cells = buildCellSpans(row);
            StringBuilder full = new StringBuilder();
            for (CellSpan span : cells) {
                if (!full.isEmpty()) {
                    full.append("  ");
                }
                full.append(span.text());
            }
            float y = row.get(0).y();
            float minX = row.get(0).xStart();
            float maxX = row.get(row.size() - 1).xEnd();
            float maxFont = row.stream().map(RawToken::fontSize).max(Float::compare).orElse(10f);
            lines.add(new LayoutLine(y, minX, maxX, maxFont, full.toString().trim(), cells));
        }
        return lines;
    }

    private List<CellSpan> buildCellSpans(List<RawToken> rowTokens) {
        List<CellSpan> spans = new ArrayList<>();
        StringBuilder currentText = new StringBuilder();
        float spanStart = rowTokens.get(0).xStart();
        float spanEnd = rowTokens.get(0).xEnd();

        for (int i = 0; i < rowTokens.size(); i++) {
            RawToken token = rowTokens.get(i);
            if (i == 0) {
                currentText.append(token.text().trim());
                continue;
            }
            float gap = token.xStart() - spanEnd;
            float columnGapThreshold = Math.max(token.fontSize() * 1.6f, 12.0f);
            if (gap > columnGapThreshold) {
                String finalized = currentText.toString().trim();
                if (!finalized.isEmpty()) {
                    spans.add(new CellSpan(spanStart, spanEnd, finalized));
                }
                currentText.setLength(0);
                currentText.append(token.text().trim());
                spanStart = token.xStart();
                spanEnd = token.xEnd();
            } else {
                if (!currentText.isEmpty() && !token.text().startsWith(" ")) {
                    currentText.append(' ');
                }
                currentText.append(token.text().trim());
                spanEnd = Math.max(spanEnd, token.xEnd());
            }
        }
        String finalized = currentText.toString().trim();
        if (!finalized.isEmpty()) {
            spans.add(new CellSpan(spanStart, spanEnd, finalized));
        }
        return spans;
    }

    private int countNonWhitespace(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    private record RawToken(float y, float xStart, float xEnd, float fontSize, String text) {
    }

    public record CellSpan(float xStart, float xEnd, String text) {
    }

    public record LayoutLine(
            float y,
            float minX,
            float maxX,
            float maxFontSize,
            String fullText,
            List<CellSpan> cells
    ) {
    }

    public record PageLayout(
            int pageNumber,
            float width,
            float height,
            String rawText,
            int nonWhitespaceChars,
            List<LayoutLine> lines
    ) {
    }
}

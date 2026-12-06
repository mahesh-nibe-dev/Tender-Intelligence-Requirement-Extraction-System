package com.analyzertensor.tis.export;

import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/**
 * Low-level PDFBox 3 layout writer providing Unicode TrueType font loading, glyph-safe sanitization,
 * automatic word-wrapping, multi-page table pagination with header repetition, oversized-row splitting,
 * and deterministic running headers/page numbers without clipping or overlapping content.
 */
final class PdfLayoutWriter implements AutoCloseable {

    static final float PAGE_WIDTH = PDRectangle.A4.getWidth();
    static final float PAGE_HEIGHT = PDRectangle.A4.getHeight();
    static final float MARGIN_X = 36f;
    static final float TOP_Y = PAGE_HEIGHT - 48f;
    static final float BOTTOM_Y = 46f;
    static final float CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN_X;

    static final Color NAVY = new Color(22, 50, 79);
    static final Color SLATE = new Color(71, 85, 105);
    static final Color LIGHT_BG = new Color(243, 246, 250);
    static final Color ALT_ROW_BG = new Color(249, 251, 253);
    static final Color BORDER = new Color(203, 213, 225);
    static final Color TEXT_DARK = new Color(24, 32, 42);
    static final Color TEXT_MUTED = new Color(90, 101, 117);
    static final Color GREEN_BG = new Color(232, 246, 238);
    static final Color GREEN_TEXT = new Color(22, 101, 52);
    static final Color AMBER_BG = new Color(254, 243, 199);
    static final Color AMBER_TEXT = new Color(146, 64, 14);
    static final Color RED_BG = new Color(254, 226, 226);
    static final Color RED_TEXT = new Color(153, 27, 27);

    private static final String BUNDLED_REGULAR_TTF = "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf";
    private static final List<String> BOLD_TTF_CANDIDATES = List.of(
            "/org/apache/pdfbox/resources/ttf/LiberationSans-Bold.ttf",
            "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
            "C:\\Windows\\Fonts\\arialbd.ttf"
    );

    private static final long MIXED_MEMORY_LIMIT_BYTES = 8L * 1024 * 1024;
    private static final float TABLE_FONT_SIZE = 7.8f;
    private static final float TABLE_HEADER_FONT_SIZE = 8.0f;
    private static final float TABLE_LINE_HEIGHT = 10.5f;
    private static final float CELL_PAD_X = 4.0f;
    private static final float CELL_PAD_Y = 3.5f;

    private final PDDocument document;
    private final PDFont regularFont;
    private final PDFont boldFont;
    private final Map<PDFont, Map<Integer, Boolean>> glyphSupportCache = new HashMap<>();

    private PDPage currentPage;
    private PDPageContentStream contentStream;
    private float cursorY;

    PdfLayoutWriter(String title, String subject) throws IOException {
        this.document = new PDDocument(MemoryUsageSetting.setupMixed(MIXED_MEMORY_LIMIT_BYTES).streamCache);
        PDDocumentInformation info = document.getDocumentInformation();
        info.setTitle(title);
        info.setAuthor("Tender Intelligence System");
        info.setSubject(subject);

        this.regularFont = loadRegularFont(document);
        this.boldFont = loadBoldFont(document, regularFont);
        startNewPage();
    }

    record TableColumn(String header, float width) {
    }

    float contentWidth() {
        return CONTENT_WIDTH;
    }

    void startNewPage() throws IOException {
        closeActiveStream();
        currentPage = new PDPage(PDRectangle.A4);
        document.addPage(currentPage);
        contentStream = new PDPageContentStream(document, currentPage);
        cursorY = TOP_Y;
    }

    void ensureSpace(float requiredHeight) throws IOException {
        if (cursorY - requiredHeight < BOTTOM_Y) {
            startNewPage();
        }
    }

    void addVerticalGap(float gap) {
        cursorY = Math.max(BOTTOM_Y, cursorY - gap);
    }

    void drawCoverBanner(String title, String subtitle, String rightBadge) throws IOException {
        float fontSizeTitle = 15f;
        float fontSizeSub = 9.5f;
        List<String> titleLines = wrapText(boldFont, fontSizeTitle, CONTENT_WIDTH - 24f, title);
        List<String> subLines = wrapText(regularFont, fontSizeSub, CONTENT_WIDTH - 24f, subtitle);
        float boxHeight = 16f + titleLines.size() * 19f + subLines.size() * 13f + 22f;
        ensureSpace(boxHeight + 8f);

        float boxBottom = cursorY - boxHeight;
        contentStream.setNonStrokingColor(NAVY);
        contentStream.addRect(MARGIN_X, boxBottom, CONTENT_WIDTH, boxHeight);
        contentStream.fill();

        float textY = cursorY - 22f;
        for (String line : titleLines) {
            drawTextLine(boldFont, fontSizeTitle, Color.WHITE, MARGIN_X + 12f, textY, line);
            textY -= 19f;
        }
        for (String line : subLines) {
            drawTextLine(regularFont, fontSizeSub, new Color(218, 228, 240), MARGIN_X + 12f, textY, line);
            textY -= 13f;
        }
        if (rightBadge != null && !rightBadge.isBlank()) {
            drawTextLine(boldFont, 8.5f, new Color(226, 236, 248), MARGIN_X + 12f, boxBottom + 8f, rightBadge);
        }
        cursorY = boxBottom - 10f;
    }

    void drawCalloutBox(String heading, String body, Color bg, Color fg) throws IOException {
        float headSize = 9.5f;
        float bodySize = 8.5f;
        float innerWidth = CONTENT_WIDTH - 16f;
        List<String> headLines = wrapText(boldFont, headSize, innerWidth, heading);
        List<String> bodyLines = wrapText(regularFont, bodySize, innerWidth, body);
        float height = 10f + headLines.size() * 12.5f + bodyLines.size() * 11.5f + 6f;

        if (cursorY - height < BOTTOM_Y && height <= (TOP_Y - BOTTOM_Y)) {
            startNewPage();
        }
        if (cursorY - height >= BOTTOM_Y) {
            float bottom = cursorY - height;
            contentStream.setNonStrokingColor(bg);
            contentStream.addRect(MARGIN_X, bottom, CONTENT_WIDTH, height);
            contentStream.fill();
            contentStream.setStrokingColor(fg);
            contentStream.setLineWidth(1.2f);
            contentStream.addRect(MARGIN_X, bottom, CONTENT_WIDTH, height);
            contentStream.stroke();

            float y = cursorY - 14f;
            for (String line : headLines) {
                drawTextLine(boldFont, headSize, fg, MARGIN_X + 8f, y, line);
                y -= 12.5f;
            }
            for (String line : bodyLines) {
                drawTextLine(regularFont, bodySize, fg, MARGIN_X + 8f, y, line);
                y -= 11.5f;
            }
            cursorY = bottom - 8f;
        } else {
            drawParagraph(boldFont, headSize, fg, heading);
            drawParagraph(regularFont, bodySize, fg, body);
        }
    }

    void drawSectionHeading(String title) throws IOException {
        ensureSpace(50f);
        addVerticalGap(4f);
        float barHeight = 20f;
        float barBottom = cursorY - barHeight;
        contentStream.setNonStrokingColor(LIGHT_BG);
        contentStream.addRect(MARGIN_X, barBottom, CONTENT_WIDTH, barHeight);
        contentStream.fill();
        contentStream.setNonStrokingColor(NAVY);
        contentStream.addRect(MARGIN_X, barBottom, 4f, barHeight);
        contentStream.fill();

        drawTextLine(boldFont, 10.5f, NAVY, MARGIN_X + 10f, barBottom + 6f, title);
        cursorY = barBottom - 8f;
    }

    void drawSubHeading(String title) throws IOException {
        ensureSpace(34f);
        drawParagraph(boldFont, 9.5f, NAVY, title);
        contentStream.setStrokingColor(BORDER);
        contentStream.setLineWidth(0.6f);
        contentStream.moveTo(MARGIN_X, cursorY + 2f);
        contentStream.lineTo(MARGIN_X + CONTENT_WIDTH, cursorY + 2f);
        contentStream.stroke();
        addVerticalGap(5f);
    }

    void drawParagraph(String text) throws IOException {
        drawParagraph(regularFont, 8.8f, TEXT_DARK, text);
    }

    void drawMutedParagraph(String text) throws IOException {
        drawParagraph(regularFont, 8.3f, TEXT_MUTED, text);
    }

    void drawBoldParagraph(String text) throws IOException {
        drawParagraph(boldFont, 8.8f, TEXT_DARK, text);
    }

    void drawIndentedParagraph(float indent, boolean bold, Color color, String text) throws IOException {
        float fontSize = 8.4f;
        float lineHeight = 11.5f;
        PDFont font = bold ? boldFont : regularFont;
        float usableWidth = Math.max(80f, CONTENT_WIDTH - indent);
        List<String> lines = wrapText(font, fontSize, usableWidth, text);
        for (String line : lines) {
            if (cursorY - lineHeight < BOTTOM_Y) {
                startNewPage();
            }
            drawTextLine(font, fontSize, color, MARGIN_X + indent, cursorY - 9f, line);
            cursorY -= lineHeight;
        }
        cursorY -= 2f;
    }

    private void drawParagraph(PDFont font, float fontSize, Color color, String text) throws IOException {
        if (text == null || text.isBlank()) {
            return;
        }
        float lineHeight = fontSize + 3.2f;
        List<String> lines = wrapText(font, fontSize, CONTENT_WIDTH, text);
        for (String line : lines) {
            if (cursorY - lineHeight < BOTTOM_Y) {
                startNewPage();
            }
            drawTextLine(font, fontSize, color, MARGIN_X, cursorY - fontSize, line);
            cursorY -= lineHeight;
        }
        cursorY -= 3f;
    }

    void drawKeyValueGrid(List<String[]> pairs) throws IOException {
        List<TableColumn> cols = List.of(
                new TableColumn("Field", 165f),
                new TableColumn("Value", CONTENT_WIDTH - 165f)
        );
        List<List<String>> rows = new ArrayList<>();
        for (String[] pair : pairs) {
            rows.add(List.of(pair[0] == null ? "" : pair[0], pair[1] == null ? "Not specified" : pair[1]));
        }
        drawTable(cols, rows);
    }

    void drawTable(List<TableColumn> columns, List<List<String>> rows) throws IOException {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        float headerHeight = 18f;
        if (cursorY - headerHeight - (TABLE_LINE_HEIGHT + 2 * CELL_PAD_Y) < BOTTOM_Y) {
            startNewPage();
        }
        drawTableHeader(columns, headerHeight, false);

        float usablePageHeight = TOP_Y - BOTTOM_Y;
        for (int r = 0; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            List<List<String>> cellLines = new ArrayList<>(columns.size());
            int maxLines = 1;
            for (int c = 0; c < columns.size(); c++) {
                String cellVal = c < row.size() && row.get(c) != null ? row.get(c) : "";
                float cellTextWidth = Math.max(20f, columns.get(c).width() - 2 * CELL_PAD_X);
                List<String> wrapped = wrapText(regularFont, TABLE_FONT_SIZE, cellTextWidth, cellVal);
                if (wrapped.isEmpty()) {
                    wrapped = List.of("");
                }
                cellLines.add(wrapped);
                maxLines = Math.max(maxLines, wrapped.size());
            }

            float fullRowHeight = maxLines * TABLE_LINE_HEIGHT + 2 * CELL_PAD_Y;
            if (cursorY - fullRowHeight >= BOTTOM_Y) {
                drawRowSlice(columns, cellLines, 0, maxLines, r % 2 == 1);
            } else if (fullRowHeight <= usablePageHeight - headerHeight - 4f) {
                startNewPage();
                drawTableHeader(columns, headerHeight, true);
                drawRowSlice(columns, cellLines, 0, maxLines, r % 2 == 1);
            } else {
                // Split very large single rows across page breaks without clipping or silent omission.
                int startLine = 0;
                while (startLine < maxLines) {
                    int capacityLines = (int) Math.floor((cursorY - BOTTOM_Y - 2 * CELL_PAD_Y) / TABLE_LINE_HEIGHT);
                    if (capacityLines < 2) {
                        startNewPage();
                        drawTableHeader(columns, headerHeight, true);
                        capacityLines = Math.max(1, (int) Math.floor((cursorY - BOTTOM_Y - 2 * CELL_PAD_Y) / TABLE_LINE_HEIGHT));
                    }
                    int endLine = Math.min(maxLines, startLine + capacityLines);
                    drawRowSlice(columns, cellLines, startLine, endLine, r % 2 == 1);
                    startLine = endLine;
                    if (startLine < maxLines) {
                        startNewPage();
                        drawTableHeader(columns, headerHeight, true);
                    }
                }
            }
        }
        addVerticalGap(6f);
    }

    private void drawTableHeader(List<TableColumn> columns, float headerHeight, boolean continuation) throws IOException {
        float bottom = cursorY - headerHeight;
        contentStream.setNonStrokingColor(NAVY);
        contentStream.addRect(MARGIN_X, bottom, CONTENT_WIDTH, headerHeight);
        contentStream.fill();

        float x = MARGIN_X;
        for (int i = 0; i < columns.size(); i++) {
            TableColumn col = columns.get(i);
            String label = continuation && i == 0 ? col.header() + " (cont.)" : col.header();
            List<String> headerWrapped = wrapText(boldFont, TABLE_HEADER_FONT_SIZE, Math.max(15f, col.width() - 2 * CELL_PAD_X), label);
            String firstLine = headerWrapped.isEmpty() ? "" : headerWrapped.get(0);
            drawTextLine(boldFont, TABLE_HEADER_FONT_SIZE, Color.WHITE, x + CELL_PAD_X, bottom + 5.5f, firstLine);
            x += col.width();
        }
        cursorY = bottom;
    }

    private void drawRowSlice(
            List<TableColumn> columns,
            List<List<String>> cellLines,
            int startLine,
            int endLine,
            boolean shaded) throws IOException {
        int lineCount = Math.max(1, endLine - startLine);
        float sliceHeight = lineCount * TABLE_LINE_HEIGHT + 2 * CELL_PAD_Y;
        float bottom = cursorY - sliceHeight;

        if (shaded) {
            contentStream.setNonStrokingColor(ALT_ROW_BG);
            contentStream.addRect(MARGIN_X, bottom, CONTENT_WIDTH, sliceHeight);
            contentStream.fill();
        }

        contentStream.setStrokingColor(BORDER);
        contentStream.setLineWidth(0.5f);
        float x = MARGIN_X;
        for (int c = 0; c < columns.size(); c++) {
            float colWidth = columns.get(c).width();
            contentStream.addRect(x, bottom, colWidth, sliceHeight);
            contentStream.stroke();

            List<String> lines = cellLines.get(c);
            for (int l = startLine; l < endLine; l++) {
                if (l < lines.size()) {
                    float textY = cursorY - CELL_PAD_Y - TABLE_FONT_SIZE - (l - startLine) * TABLE_LINE_HEIGHT;
                    drawTextLine(regularFont, TABLE_FONT_SIZE, TEXT_DARK, x + CELL_PAD_X, textY, lines.get(l));
                }
            }
            x += colWidth;
        }
        cursorY = bottom;
    }

    void finishAndWrite(java.io.OutputStream outputStream, String headerLabel, String footerLeftLabel) throws IOException {
        closeActiveStream();
        int totalPages = document.getNumberOfPages();
        for (int i = 0; i < totalPages; i++) {
            PDPage page = document.getPage(i);
            try (PDPageContentStream overlay = new PDPageContentStream(document, page, AppendMode.APPEND, true, true)) {
                if (i > 0) {
                    drawOverlayText(overlay, regularFont, 7.5f, TEXT_MUTED, MARGIN_X, PAGE_HEIGHT - 24f, headerLabel);
                    overlay.setStrokingColor(BORDER);
                    overlay.setLineWidth(0.5f);
                    overlay.moveTo(MARGIN_X, PAGE_HEIGHT - 30f);
                    overlay.lineTo(MARGIN_X + CONTENT_WIDTH, PAGE_HEIGHT - 30f);
                    overlay.stroke();
                }

                overlay.setStrokingColor(BORDER);
                overlay.setLineWidth(0.5f);
                overlay.moveTo(MARGIN_X, 34f);
                overlay.lineTo(MARGIN_X + CONTENT_WIDTH, 34f);
                overlay.stroke();

                drawOverlayText(overlay, regularFont, 7.5f, TEXT_MUTED, MARGIN_X, 22f, footerLeftLabel);
                String pageStr = sanitize(regularFont, "Page " + (i + 1) + " of " + totalPages);
                float strWidth = safeStringWidth(regularFont, 7.5f, pageStr);
                drawOverlayText(overlay, regularFont, 7.5f, TEXT_MUTED, MARGIN_X + CONTENT_WIDTH - strWidth, 22f, pageStr);
            }
        }
        document.save(outputStream);
    }

    @Override
    public void close() throws IOException {
        try {
            closeActiveStream();
        } finally {
            document.close();
        }
    }

    private void closeActiveStream() throws IOException {
        if (contentStream != null) {
            contentStream.close();
            contentStream = null;
        }
    }

    private void drawTextLine(PDFont font, float fontSize, Color color, float x, float y, String text) throws IOException {
        String safe = sanitize(font, text);
        if (safe.isEmpty()) {
            return;
        }
        contentStream.beginText();
        contentStream.setFont(font, fontSize);
        contentStream.setNonStrokingColor(color);
        contentStream.newLineAtOffset(x, y);
        contentStream.showText(safe);
        contentStream.endText();
    }

    private void drawOverlayText(
            PDPageContentStream overlay,
            PDFont font,
            float fontSize,
            Color color,
            float x,
            float y,
            String text) throws IOException {
        String safe = sanitize(font, text);
        if (safe.isEmpty()) {
            return;
        }
        overlay.beginText();
        overlay.setFont(font, fontSize);
        overlay.setNonStrokingColor(color);
        overlay.newLineAtOffset(x, y);
        overlay.showText(safe);
        overlay.endText();
    }

    List<String> wrapText(PDFont font, float fontSize, float maxWidth, String raw) throws IOException {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        String normalized = raw.replace("\r\n", "\n").replace("\r", "\n").replace("\t", "    ");
        String[] paragraphs = normalized.split("\n", -1);
        List<String> lines = new ArrayList<>();
        for (String para : paragraphs) {
            String sanitizedPara = sanitize(font, para);
            if (sanitizedPara.isEmpty()) {
                lines.add("");
                continue;
            }
            String[] words = sanitizedPara.split(" ");
            StringBuilder currentLine = new StringBuilder();
            for (String word : words) {
                if (word.isEmpty()) {
                    continue;
                }
                if (safeStringWidth(font, fontSize, word) > maxWidth) {
                    if (!currentLine.isEmpty()) {
                        lines.add(currentLine.toString());
                        currentLine.setLength(0);
                    }
                    lines.addAll(splitOversizedWord(font, fontSize, maxWidth, word));
                    continue;
                }
                String candidate = currentLine.isEmpty() ? word : currentLine + " " + word;
                if (safeStringWidth(font, fontSize, candidate) <= maxWidth) {
                    currentLine.setLength(0);
                    currentLine.append(candidate);
                } else {
                    lines.add(currentLine.toString());
                    currentLine.setLength(0);
                    currentLine.append(word);
                }
            }
            if (!currentLine.isEmpty()) {
                lines.add(currentLine.toString());
            }
        }
        return lines;
    }

    private List<String> splitOversizedWord(PDFont font, float fontSize, float maxWidth, String word) throws IOException {
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int i = 0;
        while (i < word.length()) {
            int cp = word.codePointAt(i);
            int charCount = Character.charCount(cp);
            String next = current.toString() + word.substring(i, i + charCount);
            if (!current.isEmpty() && safeStringWidth(font, fontSize, next) > maxWidth) {
                chunks.add(current.toString());
                current.setLength(0);
            }
            current.appendCodePoint(cp);
            i += charCount;
        }
        if (!current.isEmpty()) {
            chunks.add(current.toString());
        }
        return chunks;
    }

    private float safeStringWidth(PDFont font, float fontSize, String safeText) throws IOException {
        return (font.getStringWidth(safeText) / 1000f) * fontSize;
    }

    String sanitize(PDFont font, String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(raw.length());
        int i = 0;
        while (i < raw.length()) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n' || cp == '\r') {
                out.append(' ');
                continue;
            }
            if (cp == '\t') {
                out.append("    ");
                continue;
            }
            if (Character.isISOControl(cp)) {
                continue;
            }
            if (isEncodable(font, cp)) {
                out.appendCodePoint(cp);
            } else {
                out.append(fallbackForCodePoint(cp));
            }
        }
        return out.toString();
    }

    private boolean isEncodable(PDFont font, int cp) {
        Map<Integer, Boolean> fontCache = glyphSupportCache.computeIfAbsent(font, k -> new HashMap<>());
        return fontCache.computeIfAbsent(cp, codePoint -> {
            try {
                if (font instanceof PDType0Font type0) {
                    return type0.hasGlyph(codePoint);
                }
                font.encode(new String(Character.toChars(codePoint)));
                return true;
            } catch (IOException | IllegalArgumentException ex) {
                return false;
            }
        });
    }

    private static String fallbackForCodePoint(int cp) {
        return switch (cp) {
            case 0x20B9 -> "INR ";
            case 0x20AC -> "EUR ";
            case 0x2265 -> ">=";
            case 0x2264 -> "<=";
            case 0x2260 -> "!=";
            case 0x00B1 -> "+/-";
            case 0x00D7 -> "x";
            case 0x00F7 -> "/";
            case 0x00B2 -> "^2";
            case 0x00B3 -> "^3";
            case 0x2013, 0x2014 -> "-";
            case 0x2018, 0x2019 -> "'";
            case 0x201C, 0x201D -> "\"";
            case 0x2022 -> "*";
            case 0x2026 -> "...";
            case 0x00A0 -> " ";
            default -> "?";
        };
    }

    private static PDFont loadRegularFont(PDDocument doc) throws IOException {
        try (InputStream in = PdfLayoutWriter.class.getResourceAsStream(BUNDLED_REGULAR_TTF)) {
            if (in != null) {
                return PDType0Font.load(doc, in, true);
            }
        }
        return new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    }

    private static PDFont loadBoldFont(PDDocument doc, PDFont fallbackRegular) throws IOException {
        for (String candidate : BOLD_TTF_CANDIDATES) {
            if (candidate.startsWith("/org/")) {
                try (InputStream in = PdfLayoutWriter.class.getResourceAsStream(candidate)) {
                    if (in != null) {
                        return PDType0Font.load(doc, in, true);
                    }
                }
            } else {
                Path path = Path.of(candidate);
                if (Files.isRegularFile(path)) {
                    try (InputStream in = Files.newInputStream(path)) {
                        return PDType0Font.load(doc, in, true);
                    }
                }
            }
        }
        return fallbackRegular;
    }
}

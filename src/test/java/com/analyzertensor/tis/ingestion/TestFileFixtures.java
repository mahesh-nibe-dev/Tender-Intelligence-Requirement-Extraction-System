package com.analyzertensor.tis.ingestion;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Generates real synthetic binary fixtures (PDF via PDFBox, XLSX/XLS via Apache POI, PNG/JPG via ImageIO)
 * as well as intentionally corrupt/invalid variants for negative testing.
 */
public final class TestFileFixtures {

    private TestFileFixtures() {
    }

    public static byte[] validPdf(String marker) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 750);
                cs.showText("Tender Specification Document - " + marker + " - Technical Requirements");
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to build synthetic PDF", ex);
        }
    }

    public static byte[] multiPageDigitalPdfWithTable() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            PDPage page1 = new PDPage(PDRectangle.A4);
            doc.addPage(page1);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page1)) {
                cs.beginText();
                cs.setFont(bold, 14);
                cs.newLineAtOffset(50, 760);
                cs.showText("1. GENERAL REQUIREMENTS");
                cs.endText();

                cs.beginText();
                cs.setFont(regular, 11);
                cs.newLineAtOffset(50, 730);
                cs.showText("All equipment shall comply with applicable hydraulic testing standards.");
                cs.endText();

                // Two-column table separated horizontally by >120pt
                drawRow(cs, bold, 11, 690, 50, "Parameter", 300, "Requirement");
                drawRow(cs, regular, 11, 672, 50, "Design Pressure", 300, "16 bar");
                drawRow(cs, regular, 11, 654, 50, "Rated Speed", 300, "1480 rpm");
            }

            PDPage page2 = new PDPage(PDRectangle.A4);
            doc.addPage(page2);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page2)) {
                cs.beginText();
                cs.setFont(bold, 14);
                cs.newLineAtOffset(50, 760);
                cs.showText("2. COMMERCIAL SCHEDULE");
                cs.endText();

                cs.beginText();
                cs.setFont(regular, 11);
                cs.newLineAtOffset(50, 730);
                cs.showText("Delivery period shall be sixteen weeks from date of purchase order.");
                cs.endText();
            }

            doc.save(out);
            return out.toByteArray();
        }
    }

    public static byte[] scannedOnlyPdf() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            BufferedImage img = createImage(200, 80, 0xFFFFFF);
            PDImageXObject pdImage = LosslessFactory.createFromImage(doc, img);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.drawImage(pdImage, 50, 650, 200, 80);
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    public static byte[] mixedDigitalAndScannedPdf() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDPage digitalPage = new PDPage(PDRectangle.A4);
            doc.addPage(digitalPage);
            try (PDPageContentStream cs = new PDPageContentStream(doc, digitalPage)) {
                cs.beginText();
                cs.setFont(regular, 12);
                cs.newLineAtOffset(50, 750);
                cs.showText("Page 1 digital content: Bid submission terms and hydraulic schedule overview.");
                cs.endText();
            }

            PDPage scannedPage = new PDPage(PDRectangle.A4);
            doc.addPage(scannedPage);
            BufferedImage img = createImage(220, 90, 0xEEEEEE);
            PDImageXObject pdImage = LosslessFactory.createFromImage(doc, img);
            try (PDPageContentStream cs = new PDPageContentStream(doc, scannedPage)) {
                cs.drawImage(pdImage, 40, 640, 220, 90);
            }

            doc.save(out);
            return out.toByteArray();
        }
    }

    public static byte[] encryptedPdf() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage(PDRectangle.A4));
            AccessPermission ap = new AccessPermission();
            StandardProtectionPolicy policy = new StandardProtectionPolicy("owner123", "user123", ap);
            policy.setEncryptionKeyLength(128);
            doc.protect(policy);
            doc.save(out);
            return out.toByteArray();
        }
    }

    public static byte[] zeroPagePdf() throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.save(out);
            return out.toByteArray();
        }
    }

    public static byte[] corruptPdf() {
        return "%PDF-1.4\ntruncated-without-eof-marker".getBytes(StandardCharsets.US_ASCII);
    }

    public static byte[] richMultiSheetXlsx() throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            populateRichWorkbook(wb);
            wb.write(out);
            return out.toByteArray();
        }
    }

    public static byte[] richXls() throws IOException {
        try (Workbook wb = new HSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            populateRichWorkbook(wb);
            wb.write(out);
            return out.toByteArray();
        }
    }

    public static byte[] validXlsx(String marker) throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Data");
            Row row = sheet.createRow(0);
            row.createCell(0).setCellValue(marker);
            wb.write(out);
            return out.toByteArray();
        }
    }

    public static byte[] nonWorkbookZip() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write("<document/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return baos.toByteArray();
    }

    public static byte[] validXls(String marker) throws IOException {
        try (Workbook wb = new HSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("LegacySheet");
            Row row = sheet.createRow(0);
            row.createCell(0).setCellValue(marker);
            wb.write(out);
            return out.toByteArray();
        }
    }

    public static byte[] validPng(int seedColorRgb) throws IOException {
        return encodeImage("png", seedColorRgb);
    }

    public static byte[] validJpg(int seedColorRgb) throws IOException {
        return encodeImage("jpg", seedColorRgb);
    }

    public static byte[] corruptPng() {
        return new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x01, 0x02};
    }

    public static byte[] corruptJpg() {
        return new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x11, 0x22, 0x33};
    }

    private static void populateRichWorkbook(Workbook wb) {
        CreationHelper helper = wb.getCreationHelper();
        CellStyle dateStyle = wb.createCellStyle();
        dateStyle.setDataFormat(helper.createDataFormat().getFormat("yyyy-mm-dd"));

        Sheet schedule = wb.createSheet("Schedule");
        Row header = schedule.createRow(0);
        header.createCell(0).setCellValue("Equipment Schedule");
        schedule.addMergedRegion(new CellRangeAddress(0, 0, 0, 3));

        Row cols = schedule.createRow(1);
        cols.createCell(0).setCellValue("Item");
        cols.createCell(1).setCellValue("Qty");
        cols.createCell(2).setCellValue("Unit Power kW");
        cols.createCell(3).setCellValue("Total Power kW");
        cols.createCell(4).setCellValue("Delivery Date");

        Row dataRow = schedule.createRow(2);
        dataRow.createCell(0).setCellValue("Centrifugal Unit");
        dataRow.createCell(1).setCellValue(3);
        dataRow.createCell(2).setCellValue(45.5);
        dataRow.createCell(3).setCellFormula("B3*C3");
        Cell dateCell = dataRow.createCell(4);
        dateCell.setCellValue(LocalDate.of(2026, 12, 31));
        dateCell.setCellStyle(dateStyle);

        wb.createSheet("EmptySheet");

        Sheet notes = wb.createSheet("Commercial");
        Row noteRow = notes.createRow(0);
        noteRow.createCell(0).setCellValue("Bid Validity Days");
        noteRow.createCell(1).setCellValue(180);
    }

    private static void drawRow(
            PDPageContentStream cs,
            PDType1Font font,
            float size,
            float y,
            float x1,
            String col1,
            float x2,
            String col2) throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x1, y);
        cs.showText(col1);
        cs.endText();

        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x2, y);
        cs.showText(col2);
        cs.endText();
    }

    private static BufferedImage createImage(int width, int height, int rgb) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(rgb));
            g.fillRect(0, 0, width, height);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static byte[] encodeImage(String format, int rgb) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(createImage(8, 8, rgb), format, out);
        return out.toByteArray();
    }
}

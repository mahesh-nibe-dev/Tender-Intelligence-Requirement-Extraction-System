package com.analyzertensor.tis.ingestion.service;

import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.SupportedFileFormat;
import com.analyzertensor.tis.ingestion.config.IngestionProperties;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Locale;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Validates uploaded tender files without trusting client-supplied MIME types or filenames.
 */
@Service
public class FileValidationService {

    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] OLE2_MAGIC = {
            (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
            (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1
    };
    private static final byte[] PNG_MAGIC = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };
    private static final byte[] ZIP_MAGIC = {0x50, 0x4B, 0x03, 0x04};
    private static final int XLS_MIN_HEADER_BYTES = 512;
    private static final int MAX_XLSX_ZIP_ENTRIES = 5000;
    private static final int MAX_IMAGE_DIMENSION = 12_000;
    private static final long MAX_IMAGE_PIXELS = 40_000_000L;

    private final IngestionProperties properties;
    private final ChecksumService checksumService;

    public FileValidationService(IngestionProperties properties, ChecksumService checksumService) {
        this.properties = properties;
        this.checksumService = checksumService;
    }

    public ValidationOutcome validate(MultipartFile file) {
        if (file == null) {
            return ValidationOutcome.invalid("unknown", "", "application/octet-stream", 0L, null,
                    IngestionStatus.FAILED, "File part is missing.");
        }

        String rawFilename = file.getOriginalFilename();
        String clientMime = normalizeMime(file.getContentType());

        if (rawFilename == null || rawFilename.isBlank()) {
            return ValidationOutcome.invalid("unnamed", "", clientMime, safeReportedSize(file), null,
                    IngestionStatus.FAILED, "Filename must not be empty.");
        }

        String trimmedName = rawFilename.trim();
        if (containsDisallowedPathCharacters(trimmedName)) {
            return ValidationOutcome.invalid(sanitizeForDisplay(trimmedName), extractExtension(trimmedName),
                    clientMime, safeReportedSize(file), null,
                    IngestionStatus.FAILED, "Invalid filename containing disallowed path characters.");
        }

        String extension = extractExtension(trimmedName);
        Optional<SupportedFileFormat> formatOpt = SupportedFileFormat.fromExtension(extension);
        if (formatOpt.isEmpty()) {
            return ValidationOutcome.invalid(trimmedName, extension, clientMime, safeReportedSize(file), null,
                    IngestionStatus.UNSUPPORTED,
                    "Unsupported file format. Supported formats: pdf, xlsx, xls, png, jpg, jpeg.");
        }

        SupportedFileFormat format = formatOpt.get();
        long maxBytes = properties.getMaxFileSizeBytes();
        if (file.getSize() > maxBytes) {
            return ValidationOutcome.invalid(trimmedName, extension, clientMime, file.getSize(), null,
                    IngestionStatus.FAILED,
                    "File exceeds maximum allowed size of " + maxBytes + " bytes.");
        }

        byte[] content;
        try {
            content = readBoundedBytes(file, maxBytes);
        } catch (FileTooLargeException ex) {
            return ValidationOutcome.invalid(trimmedName, extension, clientMime, maxBytes + 1, null,
                    IngestionStatus.FAILED,
                    "File exceeds maximum allowed size of " + maxBytes + " bytes.");
        } catch (IOException ex) {
            return ValidationOutcome.invalid(trimmedName, extension, clientMime, safeReportedSize(file), null,
                    IngestionStatus.FAILED, "Unable to read uploaded file stream.");
        }

        if (content.length == 0) {
            return ValidationOutcome.invalid(trimmedName, extension, clientMime, 0L, null,
                    IngestionStatus.FAILED, "Uploaded file is empty.");
        }

        String checksum = checksumService.sha256Hex(content);

        if (!format.matchesClientMimeType(file.getContentType())) {
            return ValidationOutcome.invalid(trimmedName, extension, clientMime, content.length, checksum,
                    IngestionStatus.FAILED,
                    "Declared content type '" + clientMime + "' does not match file format " + format.name() + ".");
        }

        String signatureError = verifyContentSignature(format, content);
        if (signatureError != null) {
            return ValidationOutcome.invalid(trimmedName, extension, clientMime, content.length, checksum,
                    IngestionStatus.FAILED, signatureError);
        }

        return ValidationOutcome.valid(
                trimmedName,
                extension,
                format,
                format.canonicalMimeType(),
                content,
                checksum
        );
    }

    private String verifyContentSignature(SupportedFileFormat format, byte[] content) {
        return switch (format) {
            case PDF -> verifyPdf(content);
            case XLSX -> verifyXlsx(content);
            case XLS -> verifyXls(content);
            case PNG -> verifyPng(content);
            case JPG -> verifyJpg(content);
        };
    }

    private String verifyPdf(byte[] content) {
        int start = skipBomAndWhitespace(content, 64);
        if (start < 0 || !matchesPrefix(content, start, PDF_MAGIC) || content.length < 15) {
            return "File content does not match PDF signature.";
        }
        int tailStart = Math.max(0, content.length - 2048);
        String tail = new String(content, tailStart, content.length - tailStart, StandardCharsets.ISO_8859_1);
        if (!tail.contains("%%EOF")) {
            return "PDF file appears truncated or corrupt (missing %%EOF trailer).";
        }
        return null;
    }

    private String verifyXlsx(byte[] content) {
        if (!matchesPrefix(content, 0, ZIP_MAGIC)) {
            return "File content does not match XLSX OOXML archive signature.";
        }
        boolean hasContentTypes = false;
        boolean hasXlEntry = false;
        int entryCount = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_XLSX_ZIP_ENTRIES) {
                    return "XLSX archive exceeds maximum permitted ZIP entry count.";
                }
                String name = entry.getName();
                if (name == null || name.contains("..") || name.startsWith("/") || name.startsWith("\\")) {
                    return "XLSX archive contains unsafe entry path.";
                }
                if ("[Content_Types].xml".equals(name)) {
                    hasContentTypes = true;
                } else if (name.startsWith("xl/")) {
                    hasXlEntry = true;
                }
            }
        } catch (IOException ex) {
            return "XLSX archive is corrupt or unreadable.";
        }
        if (hasContentTypes && hasXlEntry) {
            return null;
        }
        return "File is not a valid XLSX workbook archive.";
    }

    private String verifyXls(byte[] content) {
        if (!matchesPrefix(content, 0, OLE2_MAGIC)) {
            return "File content does not match XLS OLE2 signature.";
        }
        if (content.length < XLS_MIN_HEADER_BYTES) {
            return "XLS file appears truncated or corrupt.";
        }
        return null;
    }

    private String verifyPng(byte[] content) {
        if (!matchesPrefix(content, 0, PNG_MAGIC)) {
            return "File content does not match PNG signature.";
        }
        return verifyDecodableImage(content, "PNG");
    }

    private String verifyJpg(byte[] content) {
        if (content.length < 4
                || content[0] != (byte) 0xFF
                || content[1] != (byte) 0xD8
                || content[2] != (byte) 0xFF) {
            return "File content does not match JPEG signature.";
        }
        if (!containsJpegEoi(content)) {
            return "JPEG file appears truncated or corrupt (missing EOI marker).";
        }
        return verifyDecodableImage(content, "JPEG");
    }

    private String verifyDecodableImage(byte[] content, String label) {
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(content))) {
            if (iis == null) {
                return label + " image is corrupt or unreadable.";
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                return label + " image is corrupt or unreadable.";
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    return label + " image is corrupt or unreadable.";
                }
                if (width > MAX_IMAGE_DIMENSION || height > MAX_IMAGE_DIMENSION
                        || (long) width * (long) height > MAX_IMAGE_PIXELS) {
                    return label + " image dimensions exceed maximum supported resolution.";
                }
                BufferedImage image = reader.read(0);
                if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
                    return label + " image is corrupt or unreadable.";
                }
                return null;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException ex) {
            return label + " image is corrupt or unreadable.";
        }
    }

    private boolean containsJpegEoi(byte[] content) {
        int start = Math.max(2, content.length - 64);
        for (int i = start; i < content.length - 1; i++) {
            if (content[i] == (byte) 0xFF && content[i + 1] == (byte) 0xD9) {
                return true;
            }
        }
        return false;
    }

    private byte[] readBoundedBytes(MultipartFile file, long maxBytes) throws IOException {
        try (InputStream in = file.getInputStream();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            long total = 0L;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new FileTooLargeException();
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private boolean containsDisallowedPathCharacters(String filename) {
        for (int i = 0; i < filename.length(); i++) {
            char ch = filename.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                return true;
            }
        }
        return filename.contains("..")
                || filename.contains("/")
                || filename.contains("\\");
    }

    private String sanitizeForDisplay(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            sb.append((ch < 0x20 || ch == 0x7F) ? '_' : ch);
        }
        String cleaned = sb.toString().replace('\\', '/');
        int lastSlash = cleaned.lastIndexOf('/');
        String base = lastSlash >= 0 ? cleaned.substring(lastSlash + 1) : cleaned;
        return base.isBlank() ? "invalid-filename" : base;
    }

    private String extractExtension(String filename) {
        int lastDot = filename.lastIndexOf('.');
        if (lastDot <= 0 || lastDot == filename.length() - 1) {
            return "";
        }
        return filename.substring(lastDot + 1).toLowerCase(Locale.ROOT);
    }

    private String normalizeMime(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return "application/octet-stream";
        }
        return contentType.trim();
    }

    private long safeReportedSize(MultipartFile file) {
        try {
            return Math.max(0L, file.getSize());
        } catch (RuntimeException ex) {
            return 0L;
        }
    }

    private int skipBomAndWhitespace(byte[] content, int maxOffset) {
        int i = 0;
        if (content.length >= 3
                && content[0] == (byte) 0xEF
                && content[1] == (byte) 0xBB
                && content[2] == (byte) 0xBF) {
            i = 3;
        }
        int limit = Math.min(content.length, maxOffset);
        while (i < limit && Character.isWhitespace(content[i] & 0xFF)) {
            i++;
        }
        return i < content.length ? i : -1;
    }

    private boolean matchesPrefix(byte[] content, int offset, byte[] prefix) {
        if (offset < 0 || content.length - offset < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (content[offset + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static final class FileTooLargeException extends RuntimeException {
    }

    public sealed interface ValidationOutcome permits ValidationOutcome.Valid, ValidationOutcome.Invalid {

        static Valid valid(
                String filename,
                String extension,
                SupportedFileFormat format,
                String canonicalContentType,
                byte[] content,
                String sha256Checksum) {
            return new Valid(filename, extension, format, canonicalContentType, content, sha256Checksum);
        }

        static Invalid invalid(
                String filename,
                String extension,
                String contentType,
                long fileSizeBytes,
                String sha256Checksum,
                IngestionStatus failureStatus,
                String reason) {
            return new Invalid(filename, extension, contentType, fileSizeBytes, sha256Checksum, failureStatus, reason);
        }

        record Valid(
                String filename,
                String extension,
                SupportedFileFormat format,
                String canonicalContentType,
                byte[] content,
                String sha256Checksum
        ) implements ValidationOutcome {
        }

        record Invalid(
                String filename,
                String extension,
                String contentType,
                long fileSizeBytes,
                String sha256Checksum,
                IngestionStatus failureStatus,
                String reason
        ) implements ValidationOutcome {
        }
    }
}

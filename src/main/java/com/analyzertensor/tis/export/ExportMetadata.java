package com.analyzertensor.tis.export;

import com.analyzertensor.tis.common.enums.ReportStatus;
import com.analyzertensor.tis.reporting.TenderReport;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.MediaType;

/**
 * Metadata describing a prepared report download including a safely sanitized attachment filename.
 */
public record ExportMetadata(
        UUID tenderId,
        String filename,
        ExportFormat format,
        MediaType contentType,
        long contentLength,
        ReportStatus reportStatus,
        Instant generatedAt
) {

    private static final int MAX_IDENTIFIER_LENGTH = 64;
    private static final Pattern DISALLOWED_FILENAME_CHARS = Pattern.compile("[^A-Za-z0-9._-]+");
    private static final Pattern REPEATED_SEPARATORS = Pattern.compile("-{2,}");

    public static String buildSafeFilename(TenderReport report, ExportFormat format) {
        UUID tenderId = report.tenderOverview().tenderId();
        String candidateRef = report.tenderOverview().tenderReferenceNumber();
        String safeIdentifier = sanitizeIdentifier(candidateRef);
        if (safeIdentifier.isBlank()) {
            safeIdentifier = tenderId.toString();
        }
        return "tender-report-" + safeIdentifier + format.extension();
    }

    static String sanitizeIdentifier(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return "";
        }
        String cleaned = rawValue
                .replace("\r", "")
                .replace("\n", "")
                .replace("..", "-")
                .replace('/', '-')
                .replace('\\', '-');
        cleaned = DISALLOWED_FILENAME_CHARS.matcher(cleaned).replaceAll("-");
        cleaned = REPEATED_SEPARATORS.matcher(cleaned).replaceAll("-");
        cleaned = stripEdgeSeparators(cleaned);
        if (cleaned.length() > MAX_IDENTIFIER_LENGTH) {
            cleaned = stripEdgeSeparators(cleaned.substring(0, MAX_IDENTIFIER_LENGTH));
        }
        if (cleaned.equals(".") || cleaned.equals("..")) {
            return "";
        }
        return cleaned;
    }

    private static String stripEdgeSeparators(String input) {
        int start = 0;
        int end = input.length();
        while (start < end && isTrimChar(input.charAt(start))) {
            start++;
        }
        while (end > start && isTrimChar(input.charAt(end - 1))) {
            end--;
        }
        return input.substring(start, end);
    }

    private static boolean isTrimChar(char ch) {
        return ch == '-' || ch == '_' || ch == '.';
    }
}

package com.analyzertensor.tis.export;

import com.analyzertensor.tis.common.exception.UnsupportedExportFormatException;
import java.util.Locale;
import org.springframework.http.MediaType;

/**
 * Supported export formats for downloading a consolidated tender intelligence report.
 */
public enum ExportFormat {

    JSON("json", MediaType.APPLICATION_JSON, ".json"),
    PDF("pdf", MediaType.APPLICATION_PDF, ".pdf");

    private final String queryValue;
    private final MediaType mediaType;
    private final String extension;

    ExportFormat(String queryValue, MediaType mediaType, String extension) {
        this.queryValue = queryValue;
        this.mediaType = mediaType;
        this.extension = extension;
    }

    public String queryValue() {
        return queryValue;
    }

    public MediaType mediaType() {
        return mediaType;
    }

    public String extension() {
        return extension;
    }

    public static ExportFormat fromQueryParam(String rawFormat) {
        if (rawFormat == null || rawFormat.isBlank()) {
            throw new UnsupportedExportFormatException(rawFormat);
        }
        String normalized = rawFormat.trim().toLowerCase(Locale.ROOT);
        for (ExportFormat value : values()) {
            if (value.queryValue.equals(normalized)) {
                return value;
            }
        }
        throw new UnsupportedExportFormatException(rawFormat);
    }
}

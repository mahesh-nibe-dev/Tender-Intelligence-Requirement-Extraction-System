package com.analyzertensor.tis.common.enums;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Supported document formats for tender pack ingestion.
 */
public enum SupportedFileFormat {
    PDF("pdf", Set.of("pdf"), "application/pdf", Set.of("application/pdf", "application/x-pdf")),
    XLSX("xlsx", Set.of("xlsx"),
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            Set.of("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")),
    XLS("xls", Set.of("xls"),
            "application/vnd.ms-excel",
            Set.of("application/vnd.ms-excel", "application/msexcel", "application/x-msexcel")),
    PNG("png", Set.of("png"), "image/png", Set.of("image/png")),
    JPG("jpg", Set.of("jpg", "jpeg"), "image/jpeg", Set.of("image/jpeg", "image/pjpeg"));

    private final String canonicalExtension;
    private final Set<String> allowedExtensions;
    private final String canonicalMimeType;
    private final Set<String> allowedMimeTypes;

    SupportedFileFormat(
            String canonicalExtension,
            Set<String> allowedExtensions,
            String canonicalMimeType,
            Set<String> allowedMimeTypes) {
        this.canonicalExtension = canonicalExtension;
        this.allowedExtensions = allowedExtensions;
        this.canonicalMimeType = canonicalMimeType;
        this.allowedMimeTypes = allowedMimeTypes;
    }

    public String canonicalExtension() {
        return canonicalExtension;
    }

    public String canonicalMimeType() {
        return canonicalMimeType;
    }

    public boolean matchesClientMimeType(String clientMimeType) {
        if (clientMimeType == null || clientMimeType.isBlank()) {
            return true;
        }
        String normalized = clientMimeType.toLowerCase(Locale.ROOT).trim();
        int semicolonIndex = normalized.indexOf(';');
        if (semicolonIndex >= 0) {
            normalized = normalized.substring(0, semicolonIndex).trim();
        }
        if ("application/octet-stream".equals(normalized)) {
            return true;
        }
        return allowedMimeTypes.contains(normalized);
    }

    public static Optional<SupportedFileFormat> fromExtension(String extension) {
        if (extension == null || extension.isBlank()) {
            return Optional.empty();
        }
        String normalized = extension.toLowerCase(Locale.ROOT).trim();
        for (SupportedFileFormat format : values()) {
            if (format.allowedExtensions.contains(normalized)) {
                return Optional.of(format);
            }
        }
        return Optional.empty();
    }
}

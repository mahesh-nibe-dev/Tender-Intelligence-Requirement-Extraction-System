package com.analyzertensor.tis.normalization;

import com.analyzertensor.tis.processing.model.NormalizedContentSegment;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Normalizes raw extracted segments into a clean, consistent internal representation
 * while preserving original coordinates and avoiding silent data loss.
 */
@Service
public class DocumentNormalizationService {

    private static final int MAX_EXCERPT_LENGTH = 500;

    public List<NormalizedContentSegment> normalize(List<NormalizedContentSegment> rawSegments) {
        if (rawSegments == null || rawSegments.isEmpty()) {
            return List.of();
        }
        return rawSegments.stream()
                .map(this::normalizeSegment)
                .toList();
    }

    private NormalizedContentSegment normalizeSegment(NormalizedContentSegment segment) {
        String normalizedText = sanitizeText(segment.extractedText());
        String excerpt = sanitizeText(segment.rawExcerpt());
        if (excerpt.isEmpty()) {
            excerpt = normalizedText.isEmpty()
                    ? "[" + segment.contentType().name() + "]"
                    : normalizedText;
        }
        if (excerpt.length() > MAX_EXCERPT_LENGTH) {
            excerpt = excerpt.substring(0, MAX_EXCERPT_LENGTH);
        }

        Map<String, Object> payload = segment.structuredPayload() != null
                ? segment.structuredPayload()
                : Map.of();

        return new NormalizedContentSegment(
                segment.tenderId(),
                segment.documentId(),
                segment.contentType(),
                segment.sourceType(),
                normalizedText,
                segment.pageNumber(),
                normalizeOptional(segment.worksheetName(), 128),
                normalizeOptional(segment.sectionName(), 256),
                segment.tableIndex(),
                segment.rowIndex(),
                segment.columnIndex(),
                normalizeOptional(segment.cellCoordinate(), 32),
                segment.extractionMethod(),
                segment.processingStatus(),
                segment.confidence(),
                payload,
                excerpt
        );
    }

    private String sanitizeText(String input) {
        if (input == null) {
            return "";
        }
        String unifiedLineEndings = input.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder cleaned = new StringBuilder(unifiedLineEndings.length());
        for (int i = 0; i < unifiedLineEndings.length(); i++) {
            char ch = unifiedLineEndings.charAt(i);
            if (ch == '\0') {
                continue;
            }
            if (ch == '\n' || ch == '\t' || !Character.isISOControl(ch)) {
                cleaned.append(ch);
            }
        }
        return cleaned.toString().trim();
    }

    private String normalizeOptional(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }
}

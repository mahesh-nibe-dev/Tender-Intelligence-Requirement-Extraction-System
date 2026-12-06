package com.analyzertensor.tis.classification;

import com.analyzertensor.tis.common.enums.CorrigendumType;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Classifies tender documents by functional role, contractual precedence rank (1–8),
 * and corrigendum metadata without inventing missing publication dates or reference numbers.
 */
@Service
public class DocumentClassificationService {

    private static final Pattern INCIDENTAL_NEGATIVE_REVISION = Pattern.compile(
            "\\b(revision\\s+history|document\\s+revision\\s+table|price\\s+revision|rate\\s+revision|"
                    + "revision\\s+of\\s+(?:rates|prices|charges)|amendment\\s+to\\s+(?:is|indian\\s+standard|iso|api)|"
                    + "subject\\s+to\\s+revision|without\\s+further\\s+revision|prepared\\s+by\\s*/\\s*rev)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern EXPLICIT_WITHDRAWAL_DOC = Pattern.compile(
            "\\b(withdrawal\\s+notice|notice\\s+of\\s+withdrawal|cancellation\\s+notice|deletion\\s+notice)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern EXPLICIT_CORRIGENDUM_HEADER = Pattern.compile(
            "\\b(corrigend(?:um|a)|addend(?:um|a)|amendment\\s*(?:no\\.?|#|notice|sheet|schedule)?|"
                    + "pre[- ]?bid\\s+clarification(?:s)?|clarification\\s*(?:no\\.?|#|notice|reply|responses?)|"
                    + "revised\\s+(?:technical\\s+specification|data\\s*sheet|boq|schedule|tender\\s+specification|requirement)|"
                    + "errata)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern FILENAME_CORRIGENDUM = Pattern.compile(
            "(?:^|[_\\-\\s])(corrigendum|corrigenda|addendum|addenda|amendment|clarification|pre[-_ ]?bid|"
                    + "revised|withdrawal|errata)(?:[_\\-\\s\\d.]|$)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern CORRIGENDUM_NUMBER_PATTERN = Pattern.compile(
            "\\b(?:corrigend(?:um|a)|addend(?:um|a)|amendment|clarification|revision|rev)"
                    + "(?:\\s+(?:no\\.|no\\b|number\\b|#|id\\b))?\\s*[:\\-#]?\\s*"
                    + "((?:[A-Z0-9]+[\\-/])*[A-Z]*\\d+[A-Z0-9\\-/]*|[IVX]+)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern DATE_LABELED_PATTERN = Pattern.compile(
            "(?:dated?|issue\\s*date|published\\s*on|release\\s*date)\\s*[:\\-]?\\s*"
                    + "(\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}|\\d{1,2}[-/]\\d{1,2}[-/]\\d{2,4}|"
                    + "\\d{1,2}[-\\s]+[A-Za-z]{3,9}[-\\s,]+\\d{2,4}|[A-Za-z]{3,9}\\s+\\d{1,2},?\\s+\\d{4})",
            Pattern.CASE_INSENSITIVE
    );

    private static final List<DateTimeFormatter> DATE_FORMATTERS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("yyyy/M/d"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("d-M-yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ofPattern("dd-MM-yy"),
            DateTimeFormatter.ofPattern("dd/MM/yy"),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMM yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMM-yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMMM yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMMM-yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMM d, yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMM d yyyy").toFormatter(Locale.ENGLISH),
            new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMMM d, yyyy").toFormatter(Locale.ENGLISH)
    );

    private final PrecedenceRankResolver precedenceRankResolver;

    public DocumentClassificationService(PrecedenceRankResolver precedenceRankResolver) {
        this.precedenceRankResolver = precedenceRankResolver;
    }

    public DocumentClassificationResult classify(
            TenderDocumentEntity document,
            List<ExtractedContentEntity> documentContents) {
        String filename = document.getOriginalFilename() == null ? "" : document.getOriginalFilename();
        String headerPreview = buildHeaderPreview(documentContents, 5, 2200);
        String combinedPreview = (filename + "\n" + headerPreview).trim();
        SourceReferenceEntity primaryRef = documentContents.isEmpty()
                ? null
                : documentContents.get(0).getSourceReference();

        CorrigendumSignal corrigendumSignal = detectCorrigendumSignal(filename, headerPreview, documentContents);
        if (corrigendumSignal.detected()) {
            DocumentRole role = DocumentRole.CORRIGENDUM;
            Short rank = precedenceRankResolver.resolveRank(role);
            String referenceNumber = extractReferenceNumber(combinedPreview);
            LocalDate issueDate = extractIssueDate(headerPreview);
            if (issueDate == null) {
                issueDate = extractIssueDate(filename);
            }
            return new DocumentClassificationResult(
                    role,
                    rank,
                    true,
                    corrigendumSignal.type(),
                    referenceNumber,
                    issueDate,
                    corrigendumSignal.title(),
                    corrigendumSignal.confidence(),
                    corrigendumSignal.evidence(),
                    primaryRef
            );
        }

        DocumentRole baseRole = classifyStandardRole(filename, headerPreview);
        Short rank = precedenceRankResolver.resolveRank(baseRole);
        String evidence = "Classified as " + baseRole.name() + " from filename/document headings: " + filename;
        return new DocumentClassificationResult(
                baseRole,
                rank,
                false,
                null,
                null,
                null,
                filename,
                baseRole == DocumentRole.UNKNOWN ? new BigDecimal("0.4000") : new BigDecimal("0.8800"),
                evidence,
                primaryRef
        );
    }

    private CorrigendumSignal detectCorrigendumSignal(
            String filename,
            String headerPreview,
            List<ExtractedContentEntity> contents) {
        String normalizedFilename = filename.replaceAll("[^A-Za-z0-9\\-_ ]", " ");
        boolean filenameMatch = FILENAME_CORRIGENDUM.matcher(normalizedFilename).find();

        String cleanedHeader = INCIDENTAL_NEGATIVE_REVISION.matcher(headerPreview).replaceAll(" ");
        boolean explicitHeaderMatch = EXPLICIT_CORRIGENDUM_HEADER.matcher(cleanedHeader).find();
        boolean withdrawalHeaderMatch = EXPLICIT_WITHDRAWAL_DOC.matcher(cleanedHeader).find();

        if (!filenameMatch && !explicitHeaderMatch && !withdrawalHeaderMatch) {
            return CorrigendumSignal.none();
        }

        String combinedForType = (filename + "\n" + cleanedHeader).toLowerCase(Locale.ROOT);
        CorrigendumType type;
        if (EXPLICIT_WITHDRAWAL_DOC.matcher(combinedForType).find()) {
            type = CorrigendumType.WITHDRAWAL_NOTICE;
        } else if (combinedForType.contains("corrigend")) {
            type = CorrigendumType.CORRIGENDUM;
        } else if (combinedForType.contains("addend")) {
            type = CorrigendumType.ADDENDUM;
        } else if (combinedForType.contains("clarification") || combinedForType.contains("pre-bid") || combinedForType.contains("pre bid")) {
            type = CorrigendumType.CLARIFICATION;
        } else if (combinedForType.contains("amendment")) {
            type = CorrigendumType.AMENDMENT;
        } else if (combinedForType.contains("revised")) {
            type = CorrigendumType.REVISED_DOCUMENT;
        } else if (combinedForType.contains("errata")) {
            type = CorrigendumType.CORRIGENDUM;
        } else {
            return CorrigendumSignal.none();
        }

        String title = resolveDocumentTitle(filename, contents);
        BigDecimal confidence = (filenameMatch && (explicitHeaderMatch || withdrawalHeaderMatch))
                ? new BigDecimal("0.9600")
                : new BigDecimal("0.8900");
        String evidence = "Matched " + type.name() + " markers in "
                + (filenameMatch ? "filename '" + filename + "'" : "document header");
        return new CorrigendumSignal(true, type, title, confidence, evidence);
    }

    private DocumentRole classifyStandardRole(String filename, String headerPreview) {
        String text = (filename + "\n" + headerPreview).toLowerCase(Locale.ROOT);

        if (containsAny(text, "special conditions", "particular conditions", "scc ", "scc_", "_scc", "special condition of contract")) {
            return DocumentRole.SPECIAL_CONDITIONS;
        }
        if (containsAny(text, "data sheet", "datasheet", "guaranteed technical particulars", "gtp", "pump schedule")) {
            return DocumentRole.DATA_SHEET;
        }
        if (containsAny(text, "technical specification", "tech spec", "technical specs", "scope of work", "design basis", "technical requirements")) {
            return DocumentRole.TECHNICAL_SPECIFICATION;
        }
        if (containsAny(text, "drawing", "p&id", "piping and instrumentation", "ga drawing", "general arrangement")) {
            return DocumentRole.DRAWING;
        }
        if (containsAny(text, "bill of quantities", "boq", "price schedule", "schedule of quantities", "schedule of rates")) {
            return DocumentRole.BOQ;
        }
        if (containsAny(text, "general conditions", "gcc", "general terms and conditions")) {
            return DocumentRole.GENERAL_CONDITIONS;
        }
        if (containsAny(text, "indian standard", "standard code", "is 1520", "api 610", "iso 5199", "is:", "asme ")) {
            return DocumentRole.STANDARD_CODE;
        }
        if (containsAny(text, "site report", "geotechnical", "soil investigation", "survey report")) {
            return DocumentRole.SITE_REPORT;
        }
        if (containsAny(text, "annexure", "appendix", "enclosure")) {
            return DocumentRole.ANNEXURE;
        }
        return DocumentRole.UNKNOWN;
    }

    private String extractReferenceNumber(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher matcher = CORRIGENDUM_NUMBER_PATTERN.matcher(text);
        while (matcher.find()) {
            String candidate = matcher.group(1);
            if (candidate != null && !candidate.isBlank()) {
                String upper = candidate.toUpperCase(Locale.ROOT);
                if (List.of("OF", "TO", "FOR", "AND", "THE", "NO", "DATE", "DATED", "ON", "IN").contains(upper)) {
                    continue;
                }
                return candidate.trim();
            }
        }
        return null;
    }

    private LocalDate extractIssueDate(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher matcher = DATE_LABELED_PATTERN.matcher(text);
        if (matcher.find()) {
            LocalDate parsed = tryParseDate(matcher.group(1));
            if (parsed != null) {
                return parsed;
            }
        }
        return null;
    }

    private LocalDate tryParseDate(String rawDate) {
        if (rawDate == null || rawDate.isBlank()) {
            return null;
        }
        String normalized = rawDate.trim().replaceAll("\\s+", " ");
        for (DateTimeFormatter formatter : DATE_FORMATTERS) {
            try {
                return LocalDate.parse(normalized, formatter);
            } catch (DateTimeParseException ignored) {
                // Try next supported format.
            }
        }
        return null;
    }

    private String buildHeaderPreview(List<ExtractedContentEntity> contents, int maxSegments, int maxChars) {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (ExtractedContentEntity content : contents) {
            if (count >= maxSegments || sb.length() >= maxChars) {
                break;
            }
            if (content.getRawText() != null && !content.getRawText().isBlank()) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(content.getRawText().trim());
                count++;
            }
        }
        if (sb.length() > maxChars) {
            return sb.substring(0, maxChars);
        }
        return sb.toString();
    }

    private String resolveDocumentTitle(String filename, List<ExtractedContentEntity> contents) {
        for (ExtractedContentEntity content : contents) {
            if (content.getRawText() == null || content.getRawText().isBlank()) {
                continue;
            }
            for (String line : content.getRawText().split("\\R")) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && trimmed.length() <= 160) {
                    return trimmed;
                }
            }
        }
        return filename;
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private record CorrigendumSignal(
            boolean detected,
            CorrigendumType type,
            String title,
            BigDecimal confidence,
            String evidence) {
        static CorrigendumSignal none() {
            return new CorrigendumSignal(false, null, null, BigDecimal.ZERO, null);
        }
    }

    public record DocumentClassificationResult(
            DocumentRole role,
            Short precedenceRank,
            boolean corrigendumLike,
            CorrigendumType corrigendumType,
            String referenceNumber,
            LocalDate issueDate,
            String title,
            BigDecimal confidence,
            String evidence,
            SourceReferenceEntity primarySourceReference) {
    }
}

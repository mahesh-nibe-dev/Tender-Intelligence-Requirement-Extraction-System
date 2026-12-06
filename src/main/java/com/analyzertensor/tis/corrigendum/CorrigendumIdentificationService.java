package com.analyzertensor.tis.corrigendum;

import com.analyzertensor.tis.classification.DocumentClassificationService.DocumentClassificationResult;
import com.analyzertensor.tis.common.enums.CorrigendumType;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Identifies corrigenda, amendments, addenda, clarifications, revised documents, and
 * withdrawal notices from classified tender documents and orders them chronologically.
 */
@Service
public class CorrigendumIdentificationService {

    private static final Pattern TRAILING_OR_EMBEDDED_INT = Pattern.compile("(\\d+)");

    private static final Map<String, Integer> ROMAN_VALUES = Map.of(
            "I", 1, "II", 2, "III", 3, "IV", 4, "V", 5,
            "VI", 6, "VII", 7, "VIII", 8, "IX", 9, "X", 10
    );

    public IdentificationResult identify(
            TenderEntity tender,
            List<ClassifiedDocumentInput> classifiedDocuments) {
        List<ClassifiedDocumentInput> corrigendumDocs = classifiedDocuments.stream()
                .filter(item -> item.classification().corrigendumLike())
                .sorted(corrigendumChronologyComparator())
                .toList();

        List<CorrigendumRecord> records = new ArrayList<>();
        List<PendingResolutionWarning> warnings = new ArrayList<>();

        int seq = 1;
        for (ClassifiedDocumentInput item : corrigendumDocs) {
            DocumentClassificationResult cls = item.classification();
            TenderDocumentEntity doc = item.document();
            UUID id = UUID.randomUUID();

            CorrigendumEntity entity = new CorrigendumEntity(
                    id,
                    tender,
                    doc,
                    cls.corrigendumType(),
                    cls.referenceNumber(),
                    cls.issueDate(),
                    seq,
                    cls.title(),
                    cls.confidence(),
                    cls.evidence(),
                    cls.primarySourceReference()
            );

            if (cls.issueDate() == null) {
                warnings.add(new PendingResolutionWarning(
                        WarningSeverity.WARNING,
                        WarningType.MISSING_PUBLICATION_DATE,
                        ExtractedValueTargetType.TENDER_METADATA,
                        doc.getId(),
                        "Corrigendum/amendment document '" + doc.getOriginalFilename()
                                + "' has no explicit publication date; chronological ordering falls back to reference number/upload time.",
                        null,
                        cls.primarySourceReference(),
                        null
                ));
            }
            if (cls.referenceNumber() == null && cls.corrigendumType() != CorrigendumType.REVISED_DOCUMENT) {
                warnings.add(new PendingResolutionWarning(
                        WarningSeverity.INFO,
                        WarningType.MISSING_REFERENCE_NUMBER,
                        ExtractedValueTargetType.TENDER_METADATA,
                        doc.getId(),
                        "Corrigendum/amendment document '" + doc.getOriginalFilename()
                                + "' does not specify an explicit reference number.",
                        null,
                        cls.primarySourceReference(),
                        null
                ));
            }

            records.add(new CorrigendumRecord(entity, item.contents()));
            seq++;
        }

        return new IdentificationResult(records, warnings);
    }

    private Comparator<ClassifiedDocumentInput> corrigendumChronologyComparator() {
        return (a, b) -> {
            LocalDate dateA = a.classification().issueDate();
            LocalDate dateB = b.classification().issueDate();
            if (dateA != null && dateB != null && !dateA.equals(dateB)) {
                return dateA.compareTo(dateB);
            }

            Integer numA = parseSequenceNumber(a.classification().referenceNumber());
            Integer numB = parseSequenceNumber(b.classification().referenceNumber());
            if (numA != null && numB != null && !numA.equals(numB)) {
                return Integer.compare(numA, numB);
            }

            Instant uploadedA = a.document().getUploadedAt();
            Instant uploadedB = b.document().getUploadedAt();
            if (uploadedA != null && uploadedB != null && !uploadedA.equals(uploadedB)) {
                return uploadedA.compareTo(uploadedB);
            }

            String nameA = a.document().getOriginalFilename() == null ? "" : a.document().getOriginalFilename();
            String nameB = b.document().getOriginalFilename() == null ? "" : b.document().getOriginalFilename();
            int nameCmp = nameA.compareToIgnoreCase(nameB);
            if (nameCmp != 0) {
                return nameCmp;
            }
            return a.document().getId().compareTo(b.document().getId());
        };
    }

    static Integer parseSequenceNumber(String referenceNumber) {
        if (referenceNumber == null || referenceNumber.isBlank()) {
            return null;
        }
        String upper = referenceNumber.trim().toUpperCase(Locale.ROOT);
        if (ROMAN_VALUES.containsKey(upper)) {
            return ROMAN_VALUES.get(upper);
        }
        Matcher matcher = TRAILING_OR_EMBEDDED_INT.matcher(upper);
        Integer lastInt = null;
        while (matcher.find()) {
            try {
                lastInt = Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ignored) {
                // Ignore overflow tokens.
            }
        }
        return lastInt;
    }

    public record ClassifiedDocumentInput(
            TenderDocumentEntity document,
            DocumentClassificationResult classification,
            List<ExtractedContentEntity> contents) {
    }

    public record CorrigendumRecord(
            CorrigendumEntity entity,
            List<ExtractedContentEntity> contents) {
    }

    public record IdentificationResult(
            List<CorrigendumRecord> corrigenda,
            List<PendingResolutionWarning> warnings) {
    }

    public record PendingResolutionWarning(
            WarningSeverity severity,
            WarningType warningType,
            ExtractedValueTargetType targetType,
            UUID targetId,
            String message,
            String detailsJson,
            SourceReferenceEntity primarySourceReference,
            SourceReferenceEntity secondarySourceReference) {
    }
}

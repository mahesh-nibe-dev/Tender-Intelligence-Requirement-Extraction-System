package com.analyzertensor.tis.extraction.bid;

import com.analyzertensor.tis.classification.DocumentClassificationService;
import com.analyzertensor.tis.classification.DocumentClassificationService.DocumentClassificationResult;
import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.extraction.bid.BidConditionClassificationService.ClassificationResult;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.BidConditionCandidate;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.ClauseContext;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.DocumentRequirementCandidate;
import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Extracts structured bid conditions and document requirements across processed
 * PDF, Excel, and OCR segments while preserving section context, tables,
 * multi-condition paragraphs, and compound AND/OR rules.
 */
@Service
public class BidEligibilityExtractionService {

    private static final Pattern SENTENCE_SPLIT = Pattern.compile(
            "(?<=(?<!\\b(?:Rs|No|Cl|Sec|Sl|Sr|Fig|Approx|Cr|Lac|Nos|Dr|St))[.!?])\\s+(?=[A-Z0-9])"
    );

    private static final Pattern COMPOUND_OPTION_BLOCK = Pattern.compile(
            "(?:\\b(?:either|or)\\b.{0,120}(?:similar\\s+(?:work|project)|worth|costing|turnover|experience)|\\(a\\).+?\\(b\\))",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL
    );

    private static final Pattern NUMBERED_OR_LETTERED_START = Pattern.compile(
            "^\\s*(?:\\d+(?:\\.\\d+)*[.)]|[-*•]|\\([a-z0-9]{1,2}\\))\\s+"
    );

    private final DocumentClassificationService documentClassifier;
    private final BidConditionClassificationService conditionClassifier;
    private final TechnicalQualificationExtractionService technicalExtractor;
    private final FinancialQualificationExtractionService financialExtractor;
    private final BidSubmissionExtractionService submissionExtractor;
    private final DocumentRequirementExtractionService documentRequirementExtractor;
    private final ObjectMapper objectMapper;

    public BidEligibilityExtractionService(
            DocumentClassificationService documentClassifier,
            BidConditionClassificationService conditionClassifier,
            TechnicalQualificationExtractionService technicalExtractor,
            FinancialQualificationExtractionService financialExtractor,
            BidSubmissionExtractionService submissionExtractor,
            DocumentRequirementExtractionService documentRequirementExtractor,
            ObjectMapper objectMapper) {
        this.documentClassifier = documentClassifier;
        this.conditionClassifier = conditionClassifier;
        this.technicalExtractor = technicalExtractor;
        this.financialExtractor = financialExtractor;
        this.submissionExtractor = submissionExtractor;
        this.documentRequirementExtractor = documentRequirementExtractor;
        this.objectMapper = objectMapper;
    }

    public ExtractionDraftBatch extractFromSegments(
            List<ExtractedContentEntity> orderedSegments,
            Map<UUID, CorrigendumEntity> corrigendaByDocId) {
        if (orderedSegments == null || orderedSegments.isEmpty()) {
            return new ExtractionDraftBatch(List.of(), List.of());
        }

        // Group segments by document cleanly while preserving document order.
        Map<UUID, List<ExtractedContentEntity>> byDoc = new LinkedHashMap<>();
        for (ExtractedContentEntity seg : orderedSegments) {
            if (seg.getProcessingStatus() == SegmentProcessingStatus.EMPTY
                    || seg.getContentKind() == ContentKind.EMPTY_PAGE
                    || seg.getContentKind() == ContentKind.EMPTY_WORKSHEET
                    || seg.getRawText() == null
                    || seg.getRawText().isBlank()) {
                continue;
            }
            byDoc.computeIfAbsent(seg.getDocument().getId(), k -> new ArrayList<>()).add(seg);
        }

        List<BidConditionCandidate> conditionCandidates = new ArrayList<>();
        List<DocumentRequirementCandidate> documentRequirements = new ArrayList<>();

        for (Map.Entry<UUID, List<ExtractedContentEntity>> entry : byDoc.entrySet()) {
            List<ExtractedContentEntity> docSegments = entry.getValue();
            TenderDocumentEntity doc = docSegments.get(0).getDocument();

            DocumentRole role = doc.getDocumentRole();
            Short precedence = doc.getPrecedenceRank();
            if (role == null || role == DocumentRole.UNKNOWN) {
                DocumentClassificationResult cls = documentClassifier.classify(doc, docSegments);
                role = cls.role();
                precedence = cls.precedenceRank();
            }
            CorrigendumEntity corrigendum = corrigendaByDocId.get(doc.getId());
            UUID corrigendumId = corrigendum != null ? corrigendum.getId() : null;

            String activeHeading = null;
            for (ExtractedContentEntity segment : docSegments) {
                SourceReferenceEntity sr = segment.getSourceReference();
                BigDecimal confidence = effectiveConfidence(segment);

                if (segment.getContentKind() == ContentKind.HEADING) {
                    activeHeading = segment.getRawText().trim();
                    ClauseContext headingCtx = new ClauseContext(
                            doc.getId(), doc.getOriginalFilename(), role, precedence, corrigendumId,
                            activeHeading, sr.getClauseNumber(), sr, confidence, false);
                    processSingleUnit(activeHeading, headingCtx, conditionCandidates, documentRequirements);
                    continue;
                }

                if (segment.getContentKind() == ContentKind.TABLE || segment.getContentKind() == ContentKind.WORKSHEET_ROW) {
                    List<List<String>> rows = readTableRows(segment);
                    if (!rows.isEmpty()) {
                        for (List<String> cells : rows) {
                            if (cells.stream().allMatch(String::isBlank) || isTableHeaderRow(cells)) {
                                continue;
                            }
                            String rowClause = formatTableRowAsClause(cells);
                            ClauseContext rowCtx = new ClauseContext(
                                    doc.getId(), doc.getOriginalFilename(), role, precedence, corrigendumId,
                                    activeHeading, sr.getClauseNumber(), sr, confidence, true);
                            processSingleUnit(rowClause, rowCtx, conditionCandidates, documentRequirements);
                        }
                        continue;
                    }
                }

                List<String> units = splitIntoCandidateUnits(segment.getRawText());
                for (String unit : units) {
                    ClauseContext ctx = new ClauseContext(
                            doc.getId(), doc.getOriginalFilename(), role, precedence, corrigendumId,
                            activeHeading, sr.getClauseNumber(), sr, confidence, false);
                    processSingleUnit(unit, ctx, conditionCandidates, documentRequirements);
                }
            }
        }

        return new ExtractionDraftBatch(conditionCandidates, documentRequirements);
    }

    private void processSingleUnit(
            String unitText,
            ClauseContext context,
            List<BidConditionCandidate> conditionCandidates,
            List<DocumentRequirementCandidate> documentRequirements) {
        ClassificationResult cls = conditionClassifier.classify(unitText, context);
        if (cls.rejectedAsFalsePositive()) {
            return;
        }

        BidConditionCandidate candidate = switch (cls.category()) {
            case FINANCIAL_QUALIFICATION -> technicalExtractor.isCompoundClause(unitText)
                    ? technicalExtractor.extract(unitText, cls, context)
                    : financialExtractor.extract(unitText, cls, context);
            case EMD, TENDER_FEE, BID_VALIDITY, SUBMISSION_DEADLINE, PRE_BID, CLARIFICATION ->
                    submissionExtractor.extract(unitText, cls, context);
            case DOCUMENT_REQUIREMENT -> {
                documentRequirements.addAll(documentRequirementExtractor.extractDocuments(unitText, cls, context));
                yield technicalExtractor.extract(unitText, cls, context);
            }
            default -> technicalExtractor.extract(unitText, cls, context);
        };

        if (cls.category() != BidConditionCategory.DOCUMENT_REQUIREMENT
                && unitText.toLowerCase(Locale.ROOT).matches(
                        ".*\\b(certificate|license|registration|balance sheet|affidavit|power of attorney|authorization|work order|gst|pan|solvency|emd proof|emd payment proof)\\b.*")) {
            documentRequirements.addAll(documentRequirementExtractor.extractDocuments(unitText, cls, context));
        }

        if (candidate != null) {
            conditionCandidates.add(candidate);
        }
    }

    private List<String> splitIntoCandidateUnits(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return List.of();
        }
        List<String> units = new ArrayList<>();
        // Preserve multi-line compound OR blocks together if they represent options (a) ... OR (b) ...
        if (COMPOUND_OPTION_BLOCK.matcher(rawText).find() && rawText.length() <= 1400) {
            units.add(rawText.replaceAll("\\s+", " ").trim());
            return units;
        }

        for (String line : rawText.split("\\R")) {
            String trimmedLine = line.trim();
            if (trimmedLine.isEmpty()) {
                continue;
            }
            if (COMPOUND_OPTION_BLOCK.matcher(trimmedLine).find()) {
                units.add(trimmedLine);
                continue;
            }
            if (NUMBERED_OR_LETTERED_START.matcher(trimmedLine).find() && trimmedLine.length() < 260) {
                units.add(trimmedLine);
                continue;
            }
            String[] sentences = SENTENCE_SPLIT.split(trimmedLine);
            for (String s : sentences) {
                String clean = s.trim();
                if (!clean.isEmpty()) {
                    units.add(clean);
                }
            }
        }
        return units;
    }

    private List<List<String>> readTableRows(ExtractedContentEntity segment) {
        if (segment.getStructuredPayload() == null || segment.getStructuredPayload().isBlank()) {
            return List.of();
        }
        try {
            Map<String, Object> payload = objectMapper.readValue(
                    segment.getStructuredPayload(), new TypeReference<>() {});
            Object rowsObj = payload.get("rows");
            if (rowsObj instanceof List<?> rawRows) {
                List<List<String>> result = new ArrayList<>();
                for (Object rowObj : rawRows) {
                    if (rowObj instanceof List<?> rawCells) {
                        result.add(rawCells.stream().map(c -> c == null ? "" : c.toString().trim()).toList());
                    }
                }
                return result;
            }
            Object cellsObj = payload.get("cells");
            if (cellsObj instanceof List<?> rawCells) {
                return List.of(rawCells.stream().map(c -> c == null ? "" : c.toString().trim()).toList());
            }
        } catch (Exception ignored) {
            // Fallback to line parsing if JSON payload unavailable
        }
        return List.of();
    }

    private boolean isTableHeaderRow(List<String> cells) {
        String joined = String.join(" ", cells).toLowerCase(Locale.ROOT);
        return (joined.contains("particular") || joined.contains("criterion") || joined.contains("description") || joined.contains("item"))
                && (joined.contains("requirement") || joined.contains("value") || joined.contains("date") || joined.contains("details"));
    }

    private String formatTableRowAsClause(List<String> cells) {
        List<String> nonEmpty = cells.stream().filter(c -> !c.isBlank()).toList();
        if (nonEmpty.size() == 2) {
            return nonEmpty.get(0) + ": " + nonEmpty.get(1);
        }
        return String.join(" — ", nonEmpty);
    }

    private BigDecimal effectiveConfidence(ExtractedContentEntity seg) {
        BigDecimal srConf = seg.getSourceReference() != null ? seg.getSourceReference().getExtractionConfidence() : null;
        return srConf != null ? srConf : new BigDecimal("0.9000");
    }

    public record ExtractionDraftBatch(
            List<BidConditionCandidate> conditionCandidates,
            List<DocumentRequirementCandidate> documentRequirements) {
    }
}

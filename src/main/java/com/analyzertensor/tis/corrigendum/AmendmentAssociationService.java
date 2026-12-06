package com.analyzertensor.tis.corrigendum;

import com.analyzertensor.tis.common.enums.AmendmentAction;
import com.analyzertensor.tis.common.enums.AmendmentAssociationStatus;
import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.CorrigendumType;
import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.ParameterGroup;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.corrigendum.CorrigendumIdentificationService.CorrigendumRecord;
import com.analyzertensor.tis.corrigendum.CorrigendumIdentificationService.PendingResolutionWarning;
import com.analyzertensor.tis.extraction.pump.ParameterAliasRegistry;
import com.analyzertensor.tis.extraction.pump.ParameterAliasRegistry.CanonicalParameter;
import com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionService;
import com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionService.QuantityInterpretation;
import com.analyzertensor.tis.normalization.UnitNormalizationService;
import com.analyzertensor.tis.normalization.UnitNormalizationService.NormalizedParameterValue;
import com.analyzertensor.tis.persistence.entity.AmendmentItemEntity;
import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Parses amendment clauses/tables inside corrigenda and associates them with target pumps,
 * parameters, quantities, or tender metadata while marking ambiguous/unmatched items honestly.
 */
@Service
public class AmendmentAssociationService {

    private static final Pattern CLAUSE_REF_PATTERN = Pattern.compile(
            "\\b(?:clause|cl\\.?|section|sec\\.?|item|sl\\.?\\s*no\\.?|sr\\.?\\s*no\\.?)\\s*[:\\-]?\\s*([A-Z0-9]+(?:\\.[A-Z0-9]+)*)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern PUMP_TAG_PATTERN = Pattern.compile(
            "\\b(?!(?:SS|CF|DN|PN|IP|IE|IS|BS|API|ASME|ASTM|ISO|VFD|MCC|PLC|DOL|KW|HP|HZ|RPM|TDH|NPSH|BHP|MLD|GPM|LPM|LPS)[-_]?\\d)"
                    + "([A-Z]{1,5}[-_]\\d{1,4}(?:[A-Z/]{1,4})?|[A-Z]{1,4}P[-_]?\\d{1,4}(?:[A-Z/]{1,4})?)\\b"
    );

    private static final Pattern FOR_READ_PATTERN = Pattern.compile(
            "(?:for|instead\\s+of|existing\\s+value)\\s+[\"']?(.+?)[\"']?\\s*,?\\s*(?:shall\\s+be\\s+)?(?:be\\s+)?read(?:\\s+as)?\\s+[\"']?(.+?)[\"']?\\.?$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern READ_INSTEAD_OF_PATTERN = Pattern.compile(
            "^.*?read\\s+[\"']?(.+?)[\"']?\\s+instead\\s+of\\s+[\"']?(.+?)[\"']?\\.?$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SHALL_BE_READ_AS_PATTERN = Pattern.compile(
            "^(.+?)\\s+(?:shall\\s+be\\s+read\\s+as|is\\s+hereby\\s+amended\\s+to|is\\s+revised\\s+to|"
                    + "amended\\s+as|revised\\s+to|modified\\s+to|changed\\s+to|replaced\\s+with|replaced\\s+by)\\s*[:\\-]?\\s*(.+?)\\.?$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern FROM_TO_PATTERN = Pattern.compile(
            "^(.+?)\\s+(?:revised|amended|modified|changed|updated|increased|decreased)\\s+from\\s+(.+?)\\s+to\\s+(.+?)\\.?$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern COLON_VALUE_PATTERN = Pattern.compile(
            "^([^:]{3,90})\\s*:\\s*(.+)$"
    );

    private static final Pattern WITHDRAWAL_CLAUSE_PATTERN = Pattern.compile(
            "\\b(withdrawn|hereby\\s+withdrawn|deleted|hereby\\s+deleted|cancelled|hereby\\s+cancelled|"
                    + "omitted|removed\\s+from\\s+scope|stand[- ]?by\\s+.*?(?:deleted|withdrawn|removed|omitted))\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern DEADLINE_PATTERN = Pattern.compile(
            "\\b(bid\\s+submission|submission\\s+date|due\\s+date|closing\\s+date|last\\s+date|pre[- ]?bid\\s+date)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern CLARIFICATION_CLAUSE_PATTERN = Pattern.compile(
            "\\b(clarification|it\\s+is\\s+clarified|clarified\\s+that|pre[- ]?bid\\s+reply|query\\s*:|reply\\s*:)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern QUANTITY_HINT_PATTERN = Pattern.compile(
            "\\b(qty|quantity|no\\.?\\s*of\\s*pumps|number\\s+of\\s+pumps|working\\s*\\+\\s*standby|\\d+\\s*w\\s*\\+\\s*\\d+\\s*s|\\d+\\s*(?:nos|units?|sets?))\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern ADDITION_PATTERN = Pattern.compile(
            "\\b(added\\s+new\\s+requirement|additional\\s+pump|new\\s+pump\\s+requirement|newly\\s+added)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SENTENCE_SPLIT = Pattern.compile(
            "(?<!\\b(?:No|Cl|Sl|Sr|Sec|Ref|Spec|Approx|Fig|Min|Max|Nos))(?<=[.!?])\\s+(?=[A-Z0-9])"
    );

    private final ParameterAliasRegistry aliasRegistry;
    private final UnitNormalizationService unitNormalizationService;
    private final PumpQuantityExtractionService quantityExtractionService;
    private final ObjectMapper objectMapper;

    public AmendmentAssociationService(
            ParameterAliasRegistry aliasRegistry,
            UnitNormalizationService unitNormalizationService,
            PumpQuantityExtractionService quantityExtractionService,
            ObjectMapper objectMapper) {
        this.aliasRegistry = aliasRegistry;
        this.unitNormalizationService = unitNormalizationService;
        this.quantityExtractionService = quantityExtractionService;
        this.objectMapper = objectMapper;
    }

    public AssociationOutput parseAndAssociate(
            TenderEntity tender,
            List<CorrigendumRecord> corrigenda,
            List<PumpRequirementEntity> pumps,
            Map<UUID, List<PumpParameterEntity>> parametersByPumpId) {
        List<AmendmentDraft> allAmendments = new ArrayList<>();
        List<PendingResolutionWarning> warnings = new ArrayList<>();

        for (CorrigendumRecord corrigendum : corrigenda) {
            CorrigendumEntity corrEntity = corrigendum.entity();
            List<ParsedAmendmentCandidate> candidates = extractCandidates(corrEntity, corrigendum.contents());

            for (ParsedAmendmentCandidate candidate : candidates) {
                AmendmentDraft draft = associateCandidate(
                        tender, corrEntity, candidate, pumps, parametersByPumpId, warnings);
                allAmendments.add(draft);
            }

            // Also detect intra-corrigendum undeclared contradictions targeting the exact same logical target.
            detectIntraCorrigendumContradictions(corrEntity, allAmendments, warnings);
        }

        return new AssociationOutput(allAmendments, warnings);
    }

    private List<ParsedAmendmentCandidate> extractCandidates(
            CorrigendumEntity corrigendum,
            List<ExtractedContentEntity> contents) {
        List<ParsedAmendmentCandidate> candidates = new ArrayList<>();
        PumpContext activeHeadingContext = new PumpContext(null, null);

        for (ExtractedContentEntity segment : contents) {
            SourceReferenceEntity sr = segment.getSourceReference();
            String rawText = segment.getRawText() == null ? "" : segment.getRawText().trim();
            if (rawText.isEmpty()) {
                continue;
            }

            if (segment.getContentKind() == ContentKind.HEADING) {
                String tag = extractFirstTag(rawText);
                activeHeadingContext = new PumpContext(tag, rawText);
                if (looksLikeActionableClause(rawText, corrigendum.getCorrigendumType())) {
                    addLineCandidate(candidates, rawText, sr, corrigendum.getCorrigendumType(), activeHeadingContext);
                }
                continue;
            }

            if (segment.getContentKind() == ContentKind.TABLE || segment.getContentKind() == ContentKind.WORKSHEET_ROW) {
                List<List<String>> rows = readTableRows(segment);
                if (!rows.isEmpty()) {
                    candidates.addAll(extractFromTableRows(rows, sr, corrigendum.getCorrigendumType(), activeHeadingContext));
                    continue;
                }
            }

            // Split lines first, then sentences within prose lines when needed.
            for (String line : rawText.split("\\R")) {
                String trimmedLine = line.trim();
                if (trimmedLine.isEmpty() || isBoilerplateHeader(trimmedLine)) {
                    continue;
                }
                if (trimmedLine.contains("|")) {
                    List<String> cells = splitPipeRow(trimmedLine);
                    if (cells.size() >= 3 && !isHeaderCells(cells)) {
                        ParsedAmendmentCandidate rowCandidate = parseTableRow(
                                cells, -1, -1, -1, -1, -1, sr, corrigendum.getCorrigendumType(), activeHeadingContext);
                        if (rowCandidate != null) {
                            candidates.add(rowCandidate);
                            continue;
                        }
                    }
                }
                String[] sentences = SENTENCE_SPLIT.split(trimmedLine);
                for (String sentence : sentences) {
                    String s = sentence.trim();
                    if (!s.isEmpty() && !isBoilerplateHeader(s)
                            && looksLikeActionableClause(s, corrigendum.getCorrigendumType())) {
                        addLineCandidate(candidates, s, sr, corrigendum.getCorrigendumType(), activeHeadingContext);
                    }
                }
            }
        }
        return candidates;
    }

    private List<ParsedAmendmentCandidate> extractFromTableRows(
            List<List<String>> rows,
            SourceReferenceEntity sr,
            CorrigendumType corrigendumType,
            PumpContext context) {
        List<ParsedAmendmentCandidate> list = new ArrayList<>();
        if (rows.isEmpty()) {
            return list;
        }
        int pumpCol = -1;
        int paramCol = -1;
        int clauseCol = -1;
        int oldCol = -1;
        int newCol = -1;
        int startRow = 0;

        List<String> firstRow = rows.get(0);
        if (isHeaderCells(firstRow)) {
            startRow = 1;
            for (int c = 0; c < firstRow.size(); c++) {
                String h = firstRow.get(c).toLowerCase(Locale.ROOT);
                if (containsAny(h, "pump", "equipment", "tag", "item")) {
                    pumpCol = c;
                } else if (containsAny(h, "parameter", "particular", "description", "specification")) {
                    paramCol = c;
                } else if (containsAny(h, "clause", "ref", "section", "sl")) {
                    clauseCol = c;
                } else if (containsAny(h, "existing", "original", "earlier", "for", "old", "read as (old)")) {
                    oldCol = c;
                } else if (containsAny(h, "revised", "amended", "be read as", "new", "modified", "clarification", "reply")) {
                    newCol = c;
                }
            }
        }

        for (int r = startRow; r < rows.size(); r++) {
            List<String> cells = rows.get(r);
            if (cells.stream().allMatch(String::isBlank)) {
                continue;
            }
            ParsedAmendmentCandidate candidate = parseTableRow(
                    cells, pumpCol, paramCol, clauseCol, oldCol, newCol, sr, corrigendumType, context);
            if (candidate != null) {
                list.add(candidate);
            }
        }
        return list;
    }

    private ParsedAmendmentCandidate parseTableRow(
            List<String> cells,
            int pumpCol,
            int paramCol,
            int clauseCol,
            int oldCol,
            int newCol,
            SourceReferenceEntity sr,
            CorrigendumType corrigendumType,
            PumpContext context) {
        String fullRow = String.join(" | ", cells).trim();
        if (fullRow.isEmpty()) {
            return null;
        }
        String pumpText = pumpCol >= 0 && pumpCol < cells.size() ? cells.get(pumpCol).trim() : null;
        String paramText = paramCol >= 0 && paramCol < cells.size() ? cells.get(paramCol).trim() : null;
        String clauseRef = clauseCol >= 0 && clauseCol < cells.size() ? cells.get(clauseCol).trim() : extractClauseRef(fullRow);
        String oldVal = oldCol >= 0 && oldCol < cells.size() ? cells.get(oldCol).trim() : null;
        String newVal = newCol >= 0 && newCol < cells.size() ? cells.get(newCol).trim() : null;

        if (newVal == null || newVal.isBlank()) {
            if (cells.size() >= 4) {
                if (pumpText == null) {
                    pumpText = cells.get(0).trim();
                }
                if (paramText == null) {
                    paramText = cells.get(1).trim();
                }
                if (oldVal == null) {
                    oldVal = cells.get(2).trim();
                }
                newVal = cells.get(cells.size() - 1).trim();
            } else if (cells.size() == 3) {
                if (paramText == null) {
                    paramText = cells.get(0).trim();
                }
                if (oldVal == null) {
                    oldVal = cells.get(1).trim();
                }
                newVal = cells.get(2).trim();
            } else if (cells.size() == 2) {
                if (paramText == null) {
                    paramText = cells.get(0).trim();
                }
                newVal = cells.get(1).trim();
            }
        }

        if (newVal == null || newVal.isBlank()) {
            return null;
        }

        String combinedContext = String.join(" ",
                pumpText == null ? "" : pumpText,
                paramText == null ? "" : paramText,
                fullRow);
        AmendmentAction action = classifyAction(fullRow, newVal, paramText, corrigendumType);
        String tag = extractFirstTag(pumpText != null && !pumpText.isBlank() ? pumpText : combinedContext);
        if (tag == null) {
            tag = context.pumpTag();
        }
        String pumpHint = (pumpText != null && !pumpText.isBlank()) ? pumpText : context.headingText();
        String explicitParamHint = (paramText != null && !paramText.isBlank()) ? paramText : inferParameterLabelFromText(combinedContext);

        return new ParsedAmendmentCandidate(
                action,
                tag,
                pumpHint,
                explicitParamHint,
                clauseRef,
                fullRow,
                oldVal,
                newVal,
                action == AmendmentAction.CLARIFIES_REQUIREMENT ? newVal : null,
                sr
        );
    }

    private void addLineCandidate(
            List<ParsedAmendmentCandidate> candidates,
            String text,
            SourceReferenceEntity sr,
            CorrigendumType corrigendumType,
            PumpContext context) {
        String clauseRef = extractClauseRef(text);
        String tag = extractFirstTag(text);
        if (tag == null) {
            tag = context.pumpTag();
        }

        if (DEADLINE_PATTERN.matcher(text).find()) {
            candidates.add(new ParsedAmendmentCandidate(
                    AmendmentAction.EXTENDS_DEADLINE,
                    null,
                    null,
                    "bid_submission_deadline",
                    clauseRef,
                    text,
                    null,
                    extractDeadlineTargetValue(text),
                    null,
                    sr
            ));
            return;
        }

        if (WITHDRAWAL_CLAUSE_PATTERN.matcher(text).find()) {
            String paramHint = inferParameterLabelFromText(text);
            candidates.add(new ParsedAmendmentCandidate(
                    AmendmentAction.WITHDRAWS_REQUIREMENT,
                    tag,
                    context.headingText(),
                    paramHint,
                    clauseRef,
                    text,
                    null,
                    "WITHDRAWN",
                    text,
                    sr
            ));
            return;
        }

        if (corrigendumType == CorrigendumType.CLARIFICATION || CLARIFICATION_CLAUSE_PATTERN.matcher(text).find()) {
            String paramHint = inferParameterLabelFromText(text);
            candidates.add(new ParsedAmendmentCandidate(
                    AmendmentAction.CLARIFIES_REQUIREMENT,
                    tag,
                    context.headingText(),
                    paramHint,
                    clauseRef,
                    text,
                    null,
                    null,
                    text,
                    sr
            ));
            return;
        }

        String oldPart = null;
        String newPart = null;
        String subjectPart = text;

        Matcher fromTo = FROM_TO_PATTERN.matcher(text);
        Matcher forRead = FOR_READ_PATTERN.matcher(text);
        Matcher readInstead = READ_INSTEAD_OF_PATTERN.matcher(text);
        Matcher shallRead = SHALL_BE_READ_AS_PATTERN.matcher(text);
        Matcher colonVal = COLON_VALUE_PATTERN.matcher(text);

        if (fromTo.matches()) {
            subjectPart = fromTo.group(1).trim();
            oldPart = fromTo.group(2).trim();
            newPart = fromTo.group(3).trim();
        } else if (forRead.matches()) {
            oldPart = forRead.group(1).trim();
            newPart = forRead.group(2).trim();
        } else if (readInstead.matches()) {
            newPart = readInstead.group(1).trim();
            oldPart = readInstead.group(2).trim();
        } else if (shallRead.matches()) {
            subjectPart = shallRead.group(1).trim();
            newPart = shallRead.group(2).trim();
        } else if (colonVal.matches()) {
            subjectPart = colonVal.group(1).trim();
            newPart = colonVal.group(2).trim();
        } else if (ADDITION_PATTERN.matcher(text).find()) {
            candidates.add(new ParsedAmendmentCandidate(
                    AmendmentAction.ADDS_REQUIREMENT,
                    tag,
                    context.headingText(),
                    inferParameterLabelFromText(text),
                    clauseRef,
                    text,
                    null,
                    text,
                    text,
                    sr
            ));
            return;
        } else {
            return;
        }

        if (newPart == null || newPart.isBlank()) {
            return;
        }
        String paramHint = inferParameterLabelFromText(subjectPart + " " + text);
        AmendmentAction action = classifyAction(text, newPart, paramHint, corrigendumType);
        candidates.add(new ParsedAmendmentCandidate(
                action,
                tag,
                context.headingText(),
                paramHint,
                clauseRef,
                text,
                oldPart,
                newPart,
                null,
                sr
        ));
    }

    private AmendmentDraft associateCandidate(
            TenderEntity tender,
            CorrigendumEntity corrigendum,
            ParsedAmendmentCandidate candidate,
            List<PumpRequirementEntity> pumps,
            Map<UUID, List<PumpParameterEntity>> parametersByPumpId,
            List<PendingResolutionWarning> warnings) {
        if (candidate.action() == AmendmentAction.EXTENDS_DEADLINE) {
            return buildDraft(tender, corrigendum, candidate, ExtractedValueTargetType.TENDER_METADATA,
                    tender.getId(), null, null, null, null, null,
                    AmendmentAssociationStatus.MATCHED, new BigDecimal("0.9200"),
                    "Tender deadline extension matched to tender metadata");
        }

        PumpMatchResult pumpMatch = matchPump(candidate, pumps);
        if (pumpMatch.status() == PumpMatchStatus.AMBIGUOUS) {
            warnings.add(new PendingResolutionWarning(
                    WarningSeverity.WARNING,
                    WarningType.AMBIGUOUS_ASSOCIATION,
                    ExtractedValueTargetType.PUMP_REQUIREMENT,
                    null,
                    "Amendment clause '" + candidate.originalExcerpt() + "' matches multiple candidate pumps ("
                            + String.join(", ", pumpMatch.candidateLabels()) + ") and cannot be assigned safely.",
                    null,
                    candidate.sourceReference(),
                    null
            ));
            return buildDraft(tender, corrigendum, candidate, ExtractedValueTargetType.PUMP_REQUIREMENT,
                    null, candidate.pumpTag(), candidate.pumpHint(), null, null, null,
                    AmendmentAssociationStatus.AMBIGUOUS, new BigDecimal("0.4500"),
                    "Ambiguous across pumps: " + String.join(", ", pumpMatch.candidateLabels()));
        }

        if (pumpMatch.status() == PumpMatchStatus.NONE) {
            warnings.add(new PendingResolutionWarning(
                    WarningSeverity.WARNING,
                    WarningType.UNMATCHED_CORRIGENDUM,
                    ExtractedValueTargetType.TENDER_METADATA,
                    corrigendum.getDocument().getId(),
                    "Corrigendum clause could not be matched to any existing extracted pump requirement: "
                            + candidate.originalExcerpt(),
                    null,
                    candidate.sourceReference(),
                    null
            ));
            return buildDraft(tender, corrigendum, candidate, ExtractedValueTargetType.TENDER_METADATA,
                    null, candidate.pumpTag(), candidate.pumpHint(), null, null, null,
                    AmendmentAssociationStatus.UNMATCHED, new BigDecimal("0.2000"),
                    "No matching pump tag or pump name found in tender");
        }

        PumpRequirementEntity pump = pumpMatch.matchedPump();
        String pumpLabel = pump.getPumpName();
        String pumpTag = pump.getPumpTag();

        if (candidate.action() == AmendmentAction.CHANGES_QUANTITY || isQuantityChange(candidate)) {
            QuantityInterpretation qty = candidate.revisedRawValue() == null
                    ? QuantityInterpretation.notStated()
                    : quantityExtractionService.extract(candidate.revisedRawValue());
            String normalizedQty = qty.status() == ExtractionValueStatus.EXTRACTED && qty.totalQuantity() != null
                    ? String.valueOf(qty.totalQuantity())
                    : candidate.revisedRawValue();
            return buildDraft(tender, corrigendum,
                    candidate.action() == AmendmentAction.WITHDRAWS_REQUIREMENT
                            ? AmendmentAction.WITHDRAWS_REQUIREMENT
                            : AmendmentAction.CHANGES_QUANTITY,
                    candidate, ExtractedValueTargetType.PUMP_QUANTITY, pump.getId(),
                    pumpTag, pumpLabel, "quantity", normalizedQty, null,
                    AmendmentAssociationStatus.MATCHED, pumpMatch.confidence(),
                    pumpMatch.evidence() + "; mapped to PUMP_QUANTITY");
        }

        // Check if explicit withdrawal targets the whole pump vs a single parameter.
        if (candidate.action() == AmendmentAction.WITHDRAWS_REQUIREMENT
                && (candidate.parameterHint() == null || isWholePumpWithdrawal(candidate))) {
            return buildDraft(tender, corrigendum, candidate, ExtractedValueTargetType.PUMP_REQUIREMENT,
                    pump.getId(), pumpTag, pumpLabel, null, "WITHDRAWN", null,
                    AmendmentAssociationStatus.MATCHED, pumpMatch.confidence(),
                    pumpMatch.evidence() + "; whole pump withdrawal");
        }

        if (candidate.action() == AmendmentAction.CLARIFIES_REQUIREMENT
                && candidate.parameterHint() == null) {
            return buildDraft(tender, corrigendum, candidate, ExtractedValueTargetType.PUMP_REQUIREMENT,
                    pump.getId(), pumpTag, pumpLabel, null, null, null,
                    AmendmentAssociationStatus.MATCHED, pumpMatch.confidence(),
                    pumpMatch.evidence() + "; pump-level clarification");
        }

        if (candidate.parameterHint() != null && !candidate.parameterHint().isBlank()) {
            CanonicalParameter canonical = aliasRegistry.resolve(candidate.parameterHint());
            List<PumpParameterEntity> pumpParams = parametersByPumpId.getOrDefault(pump.getId(), List.of());
            PumpParameterEntity matchedParam = pumpParams.stream()
                    .filter(p -> p.getParameterName().equalsIgnoreCase(canonical.canonicalName()))
                    .findFirst()
                    .orElse(null);

            UUID targetId = matchedParam != null ? matchedParam.getId() : pump.getId();
            String normalizedVal = null;
            String normalizedUnit = null;
            if (candidate.action() != AmendmentAction.WITHDRAWS_REQUIREMENT
                    && candidate.action() != AmendmentAction.CLARIFIES_REQUIREMENT
                    && candidate.revisedRawValue() != null) {
                NormalizedParameterValue norm = unitNormalizationService.normalize(
                        canonical.canonicalName(), candidate.revisedRawValue(), null);
                normalizedVal = norm.normalizedValue();
                normalizedUnit = norm.unitNormalized() != null ? norm.unitNormalized() : norm.unitOriginal();
            } else if (candidate.action() == AmendmentAction.WITHDRAWS_REQUIREMENT) {
                normalizedVal = "WITHDRAWN";
            }

            return buildDraft(tender, corrigendum, candidate, ExtractedValueTargetType.PUMP_PARAMETER,
                    targetId, pumpTag, pumpLabel, canonical.canonicalName(),
                    normalizedVal, normalizedUnit,
                    AmendmentAssociationStatus.MATCHED, pumpMatch.confidence(),
                    pumpMatch.evidence() + "; parameter '" + canonical.canonicalName() + "'");
        }

        if (candidate.action() == AmendmentAction.ADDS_REQUIREMENT) {
            return buildDraft(tender, corrigendum, candidate, ExtractedValueTargetType.PUMP_REQUIREMENT,
                    pump.getId(), pumpTag, pumpLabel, null, candidate.revisedRawValue(), null,
                    AmendmentAssociationStatus.MATCHED, pumpMatch.confidence(),
                    pumpMatch.evidence() + "; additional pump specification");
        }

        warnings.add(new PendingResolutionWarning(
                WarningSeverity.WARNING,
                WarningType.AMBIGUOUS_ASSOCIATION,
                ExtractedValueTargetType.PUMP_REQUIREMENT,
                pump.getId(),
                "Matched pump '" + pumpLabel + "' but target parameter could not be determined unambiguously: "
                        + candidate.originalExcerpt(),
                null,
                candidate.sourceReference(),
                null
        ));
        return buildDraft(tender, corrigendum, candidate, ExtractedValueTargetType.PUMP_REQUIREMENT,
                pump.getId(), pumpTag, pumpLabel, null, null, null,
                AmendmentAssociationStatus.AMBIGUOUS, new BigDecimal("0.5000"),
                pumpMatch.evidence() + "; target parameter ambiguous");
    }

    private void detectIntraCorrigendumContradictions(
            CorrigendumEntity corrigendum,
            List<AmendmentDraft> allDrafts,
            List<PendingResolutionWarning> warnings) {
        Map<String, List<AmendmentDraft>> byCorrigendumTarget = new LinkedHashMap<>();
        for (AmendmentDraft draft : allDrafts) {
            AmendmentItemEntity item = draft.entity();
            if (!item.getCorrigendum().getId().equals(corrigendum.getId())) {
                continue;
            }
            if (item.getAssociationStatus() != AmendmentAssociationStatus.MATCHED
                    || item.getAmendmentAction() == AmendmentAction.CLARIFIES_REQUIREMENT) {
                continue;
            }
            String key = item.getTargetType() + "::" + item.getTargetId() + "::"
                    + (item.getTargetParameterName() == null ? "" : item.getTargetParameterName());
            byCorrigendumTarget.computeIfAbsent(key, k -> new ArrayList<>()).add(draft);
        }

        for (List<AmendmentDraft> group : byCorrigendumTarget.values()) {
            if (group.size() < 2) {
                continue;
            }
            Set<String> distinctValues = new LinkedHashSet<>();
            for (AmendmentDraft d : group) {
                String val = d.entity().getRevisedNormalizedValue() != null
                        ? d.entity().getRevisedNormalizedValue()
                        : d.entity().getRevisedRawValue();
                if (val != null) {
                    distinctValues.add(val.trim().toLowerCase(Locale.ROOT));
                }
            }
            if (distinctValues.size() > 1) {
                for (AmendmentDraft d : group) {
                    d.entity().setAssociationStatus(AmendmentAssociationStatus.CONFLICTING);
                }
                AmendmentItemEntity first = group.get(0).entity();
                AmendmentItemEntity second = group.get(1).entity();
                warnings.add(new PendingResolutionWarning(
                        WarningSeverity.CRITICAL,
                        WarningType.CONTRADICTORY_AMENDMENT,
                        first.getTargetType(),
                        first.getTargetId(),
                        "Corrigendum '" + corrigendum.getTitle() + "' contains contradictory amendment statements for "
                                + (first.getTargetPumpName() == null ? "requirement" : first.getTargetPumpName())
                                + (first.getTargetParameterName() == null ? "" : " (" + first.getTargetParameterName() + ")")
                                + ".",
                        null,
                        first.getSourceReference(),
                        second.getSourceReference()
                ));
            }
        }
    }

    private PumpMatchResult matchPump(ParsedAmendmentCandidate candidate, List<PumpRequirementEntity> pumps) {
        if (pumps.isEmpty()) {
            return new PumpMatchResult(PumpMatchStatus.NONE, null, BigDecimal.ZERO, List.of(), "No pumps extracted");
        }

        String textForMatching = (candidate.pumpTag() == null ? "" : candidate.pumpTag() + " ")
                + (candidate.pumpHint() == null ? "" : candidate.pumpHint() + " ")
                + (candidate.originalExcerpt() == null ? "" : candidate.originalExcerpt());

        // 1. Exact tag/code match
        String extractedTag = extractFirstTag(textForMatching);
        if (extractedTag != null) {
            List<PumpRequirementEntity> tagMatches = pumps.stream()
                    .filter(p -> equalsIgnoreCaseTrim(p.getPumpTag(), extractedTag)
                            || equalsIgnoreCaseTrim(p.getPumpCode(), extractedTag))
                    .toList();
            if (tagMatches.size() == 1) {
                return new PumpMatchResult(PumpMatchStatus.SINGLE, tagMatches.get(0), new BigDecimal("0.9700"),
                        List.of(), "Matched by exact pump tag '" + extractedTag + "'");
            }
            if (tagMatches.size() > 1) {
                return new PumpMatchResult(PumpMatchStatus.AMBIGUOUS, null, new BigDecimal("0.4500"),
                        tagMatches.stream().map(PumpRequirementEntity::getPumpName).toList(),
                        "Multiple pumps share tag '" + extractedTag + "'");
            }
            return new PumpMatchResult(PumpMatchStatus.NONE, null, BigDecimal.ZERO, List.of(),
                    "No pump matches explicit tag '" + extractedTag + "'");
        }

        // 2. Match by pump name substring / distinctive tokens
        String lowerText = textForMatching.toLowerCase(Locale.ROOT);
        List<PumpRequirementEntity> nameMatches = new ArrayList<>();
        int bestScore = 0;
        for (PumpRequirementEntity pump : pumps) {
            String name = pump.getPumpName() == null ? "" : pump.getPumpName().toLowerCase(Locale.ROOT);
            int score = scoreNameMatch(lowerText, name);
            if (score > bestScore && score >= 2) {
                bestScore = score;
                nameMatches.clear();
                nameMatches.add(pump);
            } else if (score == bestScore && score >= 2) {
                nameMatches.add(pump);
            }
        }

        if (nameMatches.size() == 1) {
            return new PumpMatchResult(PumpMatchStatus.SINGLE, nameMatches.get(0), new BigDecimal("0.9000"),
                    List.of(), "Matched by pump name '" + nameMatches.get(0).getPumpName() + "'");
        }
        if (nameMatches.size() > 1) {
            return new PumpMatchResult(PumpMatchStatus.AMBIGUOUS, null, new BigDecimal("0.4500"),
                    nameMatches.stream().map(PumpRequirementEntity::getPumpName).toList(),
                    "Matched multiple pumps equally by name");
        }

        // 3. Generic "pump" reference with no tag/specific name when 2+ pumps exist -> AMBIGUOUS (never guess!)
        if (lowerText.contains("pump") && pumps.size() > 1) {
            return new PumpMatchResult(PumpMatchStatus.AMBIGUOUS, null, new BigDecimal("0.4000"),
                    pumps.stream().map(PumpRequirementEntity::getPumpName).toList(),
                    "Generic pump reference without tag or distinctive pump name across multiple tender pumps");
        }

        // Only allow single-pump default fallback if tender has exactly 1 pump AND text actually mentions pump/relevant parameter
        if (pumps.size() == 1 && (lowerText.contains("pump") || candidate.parameterHint() != null)) {
            PumpRequirementEntity single = pumps.get(0);
            return new PumpMatchResult(PumpMatchStatus.SINGLE, single, new BigDecimal("0.8200"),
                    List.of(), "Matched tender's sole pump '" + single.getPumpName() + "'");
        }

        return new PumpMatchResult(PumpMatchStatus.NONE, null, BigDecimal.ZERO, List.of(), "No matching pump");
    }

    private int scoreNameMatch(String clauseLower, String pumpNameLower) {
        if (pumpNameLower.isBlank()) {
            return 0;
        }
        if (clauseLower.contains(pumpNameLower)) {
            return 100;
        }
        String[] tokens = pumpNameLower.replaceAll("[^a-z0-9\\s]", " ").split("\\s+");
        int hits = 0;
        for (String token : tokens) {
            if (token.length() <= 2 || token.equals("pump") || token.equals("pumps") || token.equals("set")) {
                continue;
            }
            if (clauseLower.contains(token)) {
                hits += 2;
            }
        }
        return hits;
    }

    private AmendmentDraft buildDraft(
            TenderEntity tender,
            CorrigendumEntity corrigendum,
            ParsedAmendmentCandidate candidate,
            ExtractedValueTargetType targetType,
            UUID targetId,
            String pumpTag,
            String pumpName,
            String parameterName,
            String normalizedVal,
            String normalizedUnit,
            AmendmentAssociationStatus status,
            BigDecimal confidence,
            String evidence) {
        return buildDraft(tender, corrigendum, candidate.action(), candidate, targetType, targetId,
                pumpTag, pumpName, parameterName, normalizedVal, normalizedUnit, status, confidence, evidence);
    }

    private AmendmentDraft buildDraft(
            TenderEntity tender,
            CorrigendumEntity corrigendum,
            AmendmentAction action,
            ParsedAmendmentCandidate candidate,
            ExtractedValueTargetType targetType,
            UUID targetId,
            String pumpTag,
            String pumpName,
            String parameterName,
            String normalizedVal,
            String normalizedUnit,
            AmendmentAssociationStatus status,
            BigDecimal confidence,
            String evidence) {
        AmendmentItemEntity item = new AmendmentItemEntity(
                UUID.randomUUID(),
                tender,
                corrigendum,
                candidate.sourceReference(),
                action,
                targetType,
                targetId,
                pumpTag,
                pumpName,
                parameterName,
                candidate.clauseReference(),
                candidate.originalExcerpt(),
                candidate.revisedRawValue(),
                normalizedVal,
                normalizedUnit,
                candidate.clarificationNotes(),
                status,
                confidence,
                evidence,
                null
        );
        return new AmendmentDraft(item, candidate.originalValueExcerpt());
    }

    private AmendmentAction classifyAction(
            String fullText,
            String revisedVal,
            String paramHint,
            CorrigendumType corrigendumType) {
        String lower = fullText.toLowerCase(Locale.ROOT);
        if (WITHDRAWAL_CLAUSE_PATTERN.matcher(lower).find()
                || (revisedVal != null && WITHDRAWAL_CLAUSE_PATTERN.matcher(revisedVal.toLowerCase(Locale.ROOT)).find())) {
            return AmendmentAction.WITHDRAWS_REQUIREMENT;
        }
        if (DEADLINE_PATTERN.matcher(lower).find()) {
            return AmendmentAction.EXTENDS_DEADLINE;
        }
        if (corrigendumType == CorrigendumType.CLARIFICATION || CLARIFICATION_CLAUSE_PATTERN.matcher(lower).find()) {
            return AmendmentAction.CLARIFIES_REQUIREMENT;
        }
        if (QUANTITY_HINT_PATTERN.matcher(lower).find()
                || (paramHint != null && paramHint.toLowerCase(Locale.ROOT).contains("quantity"))) {
            return AmendmentAction.CHANGES_QUANTITY;
        }
        if (ADDITION_PATTERN.matcher(lower).find()) {
            return AmendmentAction.ADDS_REQUIREMENT;
        }
        if (paramHint != null) {
            return AmendmentAction.MODIFIES_PARAMETER;
        }
        return AmendmentAction.REPLACES_VALUE;
    }

    private boolean isQuantityChange(ParsedAmendmentCandidate candidate) {
        if (candidate.parameterHint() != null && candidate.parameterHint().equalsIgnoreCase("quantity")) {
            return true;
        }
        return QUANTITY_HINT_PATTERN.matcher(candidate.originalExcerpt()).find()
                && (candidate.parameterHint() == null || candidate.parameterHint().equals("quantity"));
    }

    private boolean isWholePumpWithdrawal(ParsedAmendmentCandidate candidate) {
        String lower = candidate.originalExcerpt().toLowerCase(Locale.ROOT);
        return lower.contains("standby pump")
                || lower.contains("stand-by pump")
                || (lower.contains("pump") && candidate.parameterHint() == null);
    }

    private String inferParameterLabelFromText(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (QUANTITY_HINT_PATTERN.matcher(lower).find() && !lower.contains("capacity")) {
            return "quantity";
        }
        List<String> knownHints = List.of(
                "flow rate", "rated flow", "design flow", "capacity", "discharge",
                "total dynamic head", "total head", "rated head", "tdh", "discharge head", "suction head",
                "motor power", "motor rating", "rated power", "power rating", "bhp",
                "npshr", "npsha", "speed", "rpm", "voltage", "frequency", "phase",
                "casing material", "impeller material", "shaft material", "material of construction", "moc",
                "seal type", "mechanical seal", "efficiency", "operating temperature", "operating pressure",
                "head", "power"
        );
        for (String hint : knownHints) {
            if (lower.contains(hint)) {
                return hint;
            }
        }
        // Check unit fallback when label omitted
        if (lower.matches(".*\\b\\d+(?:\\.\\d+)?\\s*(m3/h|m³/h|m3/hr|l/s|lps|lpm|gpm|mld)\\b.*")) {
            return "flow rate";
        }
        if (lower.matches(".*\\b\\d+(?:\\.\\d+)?\\s*(kw|hp|bhp)\\b.*")) {
            return "motor power";
        }
        if (lower.matches(".*\\b\\d{3,5}\\s*(rpm|r\\.p\\.m\\.?)\\b.*")) {
            return "speed";
        }
        return null;
    }

    private boolean looksLikeActionableClause(String line, CorrigendumType corrigendumType) {
        String lower = line.toLowerCase(Locale.ROOT);
        if (line.length() < 8) {
            return false;
        }
        if (corrigendumType == CorrigendumType.CLARIFICATION) {
            return CLARIFICATION_CLAUSE_PATTERN.matcher(lower).find()
                    || lower.contains(":")
                    || extractFirstTag(line) != null
                    || inferParameterLabelFromText(line) != null;
        }
        return FOR_READ_PATTERN.matcher(line).matches()
                || READ_INSTEAD_OF_PATTERN.matcher(line).matches()
                || SHALL_BE_READ_AS_PATTERN.matcher(line).matches()
                || FROM_TO_PATTERN.matcher(line).matches()
                || WITHDRAWAL_CLAUSE_PATTERN.matcher(line).find()
                || DEADLINE_PATTERN.matcher(line).find()
                || ADDITION_PATTERN.matcher(line).find()
                || CLARIFICATION_CLAUSE_PATTERN.matcher(line).find()
                || (COLON_VALUE_PATTERN.matcher(line).matches() && inferParameterLabelFromText(line) != null);
    }

    private boolean isBoilerplateHeader(String line) {
        String lower = line.toLowerCase(Locale.ROOT).trim();
        return lower.startsWith("corrigendum no")
                || lower.startsWith("addendum no")
                || lower.startsWith("amendment no")
                || lower.startsWith("pre-bid clarification")
                || lower.startsWith("issued on")
                || lower.startsWith("dated:")
                || lower.startsWith("date:")
                || lower.startsWith("tender id")
                || lower.startsWith("tender ref");
    }

    private boolean isHeaderCells(List<String> cells) {
        String joined = String.join(" ", cells).toLowerCase(Locale.ROOT);
        return (containsAny(joined, "existing", "original", "clause", "parameter", "particular", "pump")
                && containsAny(joined, "revised", "amended", "be read as", "clarification", "reply", "new"));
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
            // Fall back to pipe parsing in caller.
        }
        return List.of();
    }

    private List<String> splitPipeRow(String line) {
        String[] parts = line.split("\\|");
        List<String> cells = new ArrayList<>();
        for (String p : parts) {
            String trimmed = p.trim();
            if (!trimmed.isEmpty()) {
                cells.add(trimmed);
            }
        }
        return cells;
    }

    private String extractClauseRef(String text) {
        Matcher matcher = CLAUSE_REF_PATTERN.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private String extractFirstTag(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher matcher = PUMP_TAG_PATTERN.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private String extractDeadlineTargetValue(String text) {
        int colonIdx = text.indexOf(':');
        if (colonIdx > 0 && colonIdx < text.length() - 1) {
            return text.substring(colonIdx + 1).trim();
        }
        return text;
    }

    private boolean equalsIgnoreCaseTrim(String a, String b) {
        return a != null && b != null && a.trim().equalsIgnoreCase(b.trim());
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private record PumpContext(String pumpTag, String headingText) {
    }

    private enum PumpMatchStatus {
        SINGLE, AMBIGUOUS, NONE
    }

    private record PumpMatchResult(
            PumpMatchStatus status,
            PumpRequirementEntity matchedPump,
            BigDecimal confidence,
            List<String> candidateLabels,
            String evidence) {
    }

    private record ParsedAmendmentCandidate(
            AmendmentAction action,
            String pumpTag,
            String pumpHint,
            String parameterHint,
            String clauseReference,
            String originalExcerpt,
            String originalValueExcerpt,
            String revisedRawValue,
            String clarificationNotes,
            SourceReferenceEntity sourceReference) {
    }

    public record AmendmentDraft(
            AmendmentItemEntity entity,
            String originalValueExcerpt) {
    }

    public record AssociationOutput(
            List<AmendmentDraft> amendmentDrafts,
            List<PendingResolutionWarning> warnings) {
    }
}

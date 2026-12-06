package com.analyzertensor.tis.extraction.pump;

import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.EquipmentType;
import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.common.enums.ParameterGroup;
import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.common.enums.WarningSeverity;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.extraction.pump.EquipmentClassifierService.ClassificationResult;
import com.analyzertensor.tis.extraction.pump.ParameterAliasRegistry.CanonicalParameter;
import com.analyzertensor.tis.extraction.pump.PumpExtractionModels.ExtractedParameterObservation;
import com.analyzertensor.tis.extraction.pump.PumpExtractionModels.ExtractedQuantityObservation;
import com.analyzertensor.tis.extraction.pump.PumpExtractionModels.PendingWarning;
import com.analyzertensor.tis.extraction.pump.PumpExtractionModels.PumpCandidateDraft;
import com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionService.QuantityInterpretation;
import com.analyzertensor.tis.normalization.UnitNormalizationService;
import com.analyzertensor.tis.normalization.UnitNormalizationService.NormalizedParameterValue;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Extracts pump identities, quantities, and dynamic technical parameters across paragraphs,
 * key-value datasheets, multi-pump row tables, transposed column tables, and Excel worksheets.
 */
@Service
public class PumpParameterExtractionService {

    private static final Logger log = LoggerFactory.getLogger(PumpParameterExtractionService.class);

    private static final Pattern SENTENCE_SPLIT = Pattern.compile(
            "(?<!\\b(?:Nos|No|nos|no|Sr|Sl|Rs|Approx|approx|Min|min|Max|max|Temp|temp|Fig|fig|Ref|ref|Cl|cl|Sec|sec|Dia|dia|Spec|spec))(?<=[.!?])\\s+(?=[A-Z0-9])"
    );

    private static final Pattern PUMP_TAG_INLINE = Pattern.compile(
            "\\b(?:Tag(?:\\s*No\\.?)?\\s*[:\\-]?\\s*)?(?!(?:SS|CF|DN|PN|IP|IE|IS|BS|API|ASME|ASTM|ISO|VFD|MCC|PLC|DOL|KW|HP|HZ|RPM|TDH|NPSH|BHP|MLD|GPM|LPM|LPS)[-_]?\\d)([A-Z]{1,5}[-_]\\d{1,4}(?:[A-Z/]{1,4})?|[A-Z]{1,4}P[-_]?\\d{1,4}(?:[A-Z/]{1,4})?)\\b"
    );

    private static final Pattern KEY_VALUE_LINE = Pattern.compile(
            "^\\s*(?:\\d+\\.?\\s+)?([A-Za-z][A-Za-z0-9\\s/().,&\\-]{1,65}?)\\s*(?::|=|\\s-\\s)\\s*(.+?)\\s*$"
    );

    private static final Pattern SPECIAL_REQ_PATTERN = Pattern.compile(
            "\\b(witness\\s+test|hydraulic\\s+test|non[- ]clog|explosion[- ]proof|flameproof|atex|api\\s*610|epoxy\\s+coated|hydrostatic\\s+test|vibration\\s+test|performance\\s+test|dry\\s+run\\s+protection|vfd\\s+compatible)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern INLINE_FLOW = Pattern.compile(
            "\\b(\\d+(?:\\.\\d+)?)\\s*(m3/h|m³/h|m3/hr|l/s|lps|lpm|gpm|mld)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern INLINE_HEAD = Pattern.compile(
            "\\b(?:head|tdh)\\s*(?:of|:|=)?\\s*(\\d+(?:\\.\\d+)?)\\s*(m|mwc|ft)\\b|\\b(\\d+(?:\\.\\d+)?)\\s*(m|mwc|ft)\\s+(?:head|tdh)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern INLINE_POWER = Pattern.compile(
            "\\b(\\d+(?:\\.\\d+)?)\\s*(kw|hp|bhp)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern INLINE_SPEED = Pattern.compile(
            "\\b(\\d{3,5})\\s*(rpm|r\\.p\\.m\\.?)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern INLINE_VOLTAGE = Pattern.compile(
            "\\b(\\d{2,5})\\s*(v|vac|kv|volts?)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern INLINE_FREQ = Pattern.compile(
            "\\b(\\d{2,3})\\s*(hz|hertz)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private final EquipmentClassifierService classifierService;
    private final PumpQuantityExtractionService quantityService;
    private final ParameterAliasRegistry aliasRegistry;
    private final UnitNormalizationService unitNormalizationService;
    private final ObjectMapper objectMapper;

    public PumpParameterExtractionService(
            EquipmentClassifierService classifierService,
            PumpQuantityExtractionService quantityService,
            ParameterAliasRegistry aliasRegistry,
            UnitNormalizationService unitNormalizationService,
            ObjectMapper objectMapper) {
        this.classifierService = classifierService;
        this.quantityService = quantityService;
        this.aliasRegistry = aliasRegistry;
        this.unitNormalizationService = unitNormalizationService;
        this.objectMapper = objectMapper;
    }

    public ExtractionRunOutput extractFromContents(List<ExtractedContentEntity> contents) {
        List<PumpCandidateDraft> drafts = new ArrayList<>();
        List<PendingWarning> warnings = new ArrayList<>();

        if (contents == null || contents.isEmpty()) {
            return new ExtractionRunOutput(drafts, warnings);
        }

        // Track active pump context per section within a document.
        String lastDocumentId = null;
        String lastSection = null;
        List<PumpCandidateDraft> activeSectionPumps = new ArrayList<>();
        boolean[] sectionAnchoredByHeading = new boolean[]{false};

        int i = 0;
        while (i < contents.size()) {
            ExtractedContentEntity segment = contents.get(i);
            String docId = segment.getDocument().getId().toString();
            String section = segment.getSourceReference().getSectionName();

            if (!docId.equals(lastDocumentId)) {
                lastDocumentId = docId;
                lastSection = section;
                activeSectionPumps.clear();
                sectionAnchoredByHeading[0] = false;
            } else if (section != null && !section.equals(lastSection)) {
                lastSection = section;
                activeSectionPumps.clear();
                sectionAnchoredByHeading[0] = false;
            }

            if (segment.getContentKind() == ContentKind.EMPTY_PAGE
                    || segment.getContentKind() == ContentKind.EMPTY_WORKSHEET
                    || segment.getRawText().isBlank()) {
                i++;
                continue;
            }

            if (segment.getContentKind() == ContentKind.WORKSHEET_ROW) {
                String sheetName = segment.getSourceReference().getSheetName();
                List<ExtractedContentEntity> sheetRows = new ArrayList<>();
                while (i < contents.size()
                        && contents.get(i).getDocument().getId().toString().equals(docId)
                        && contents.get(i).getContentKind() == ContentKind.WORKSHEET_ROW
                        && java.util.Objects.equals(contents.get(i).getSourceReference().getSheetName(), sheetName)) {
                    sheetRows.add(contents.get(i));
                    i++;
                }
                processExcelSheetRows(sheetRows, drafts, warnings, activeSectionPumps);
                continue;
            }

            if (segment.getContentKind() == ContentKind.TABLE) {
                processPdfTableSegment(segment, drafts, warnings, activeSectionPumps);
                i++;
                continue;
            }

            // HEADING, PARAGRAPH, OCR_BLOCK
            processTextSegment(segment, drafts, warnings, activeSectionPumps, sectionAnchoredByHeading);
            i++;
        }

        return new ExtractionRunOutput(drafts, warnings);
    }

    private void processTextSegment(
            ExtractedContentEntity segment,
            List<PumpCandidateDraft> drafts,
            List<PendingWarning> warnings,
            List<PumpCandidateDraft> activeSectionPumps,
            boolean[] sectionAnchoredByHeading) {
        SourceReferenceEntity sr = segment.getSourceReference();
        Short precedence = segment.getDocument().getPrecedenceRank();
        BigDecimal baseConfidence = effectiveSegmentConfidence(segment, new BigDecimal("0.8200"));
        String text = segment.getRawText();

        if (segment.getContentKind() == ContentKind.HEADING) {
            ClassificationResult cls = classifierService.classify(text, text);
            if (cls.equipmentType() == EquipmentType.PUMP) {
                PumpCandidateDraft draft = findOrCreatePump(
                        drafts,
                        extractPumpNameFromText(text),
                        extractInlineTag(text),
                        cls,
                        extractConfiguration(text),
                        sr
                );
                QuantityInterpretation qty = quantityService.extract(text);
                if (qty.status() != ExtractionValueStatus.NOT_STATED) {
                    draft.getQuantities().add(toQuantityObservation(qty, sr, precedence, baseConfidence));
                }
                activeSectionPumps.clear();
                activeSectionPumps.add(draft);
                sectionAnchoredByHeading[0] = true;
            }
            return;
        }

        String[] lines = text.split("\\R");
        List<String> keyValueLines = new ArrayList<>();
        List<String> proseLines = new ArrayList<>();

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            Matcher kv = KEY_VALUE_LINE.matcher(trimmed);
            if (kv.matches() && isLikelyParameterKey(kv.group(1))) {
                keyValueLines.add(trimmed);
            } else {
                proseLines.add(trimmed);
            }
        }

        // Evaluate prose lines for pump identity declarations or multi-pump mentions.
        String proseBlock = String.join(" ", proseLines);
        PumpCandidateDraft sectionNewPump = null;

        if (!proseBlock.isBlank()) {
            // Split sentences carefully without breaking on abbreviations like "Nos." or "Sr."
            String[] sentences = SENTENCE_SPLIT.split(proseBlock);
            for (String sentence : sentences) {
                ClassificationResult cls = classifierService.classify(sentence, sentence);
                if (cls.equipmentType() == EquipmentType.PUMP) {
                    String name = extractPumpNameFromText(sentence);
                    String tag = extractInlineTag(sentence);
                    PumpCandidateDraft draft;
                    if (sectionAnchoredByHeading[0]
                            && activeSectionPumps.size() == 1
                            && (tag == null || tag.equalsIgnoreCase(activeSectionPumps.get(0).getPumpTag()))) {
                        draft = activeSectionPumps.get(0);
                        String cfg = extractConfiguration(sentence);
                        if (draft.getConfiguration() == null && cfg != null) {
                            draft.setConfiguration(cfg);
                        }
                    } else {
                        draft = findOrCreatePump(
                                drafts, name, tag, cls, extractConfiguration(sentence), sr);
                        if (!activeSectionPumps.contains(draft)) {
                            activeSectionPumps.add(draft);
                        }
                    }
                    sectionNewPump = draft;
                    QuantityInterpretation qty = quantityService.extract(sentence);
                    if (qty.status() != ExtractionValueStatus.NOT_STATED) {
                        draft.getQuantities().add(toQuantityObservation(qty, sr, precedence, baseConfidence));
                    }
                    extractInlineParametersFromProse(sentence, draft, sr, precedence, baseConfidence);
                    extractSpecialRequirements(sentence, draft);
                } else if (!activeSectionPumps.isEmpty() && activeSectionPumps.size() == 1) {
                    PumpCandidateDraft current = activeSectionPumps.get(0);
                    if (SPECIAL_REQ_PATTERN.matcher(sentence).find()) {
                        extractSpecialRequirements(sentence, current);
                    }
                }
            }
        }

        // Attach key-value parameter lines safely
        if (!keyValueLines.isEmpty()) {
            PumpCandidateDraft target = resolveKeyValueTarget(
                    keyValueLines, activeSectionPumps, sectionNewPump, drafts, sr, precedence, baseConfidence, warnings);
            if (target != null) {
                for (String kvLine : keyValueLines) {
                    Matcher kv = KEY_VALUE_LINE.matcher(kvLine);
                    if (kv.matches()) {
                        applyKeyValueToPump(target, kv.group(1), null, kv.group(2), kvLine, sr, precedence, baseConfidence);
                    }
                }
            }
        }
    }

    private void processPdfTableSegment(
            ExtractedContentEntity segment,
            List<PumpCandidateDraft> drafts,
            List<PendingWarning> warnings,
            List<PumpCandidateDraft> activeSectionPumps) {
        List<List<String>> rows = readPdfTableRows(segment);
        if (rows.isEmpty()) {
            return;
        }
        List<TableRowWrapper> wrappedRows = rows.stream()
                .map(r -> new TableRowWrapper(r, segment.getSourceReference()))
                .toList();
        Short precedence = segment.getDocument().getPrecedenceRank();
        BigDecimal confidence = effectiveSegmentConfidence(segment, new BigDecimal("0.8600"));
        processStructuredTable(wrappedRows, drafts, warnings, activeSectionPumps, precedence, confidence);
    }

    private void processExcelSheetRows(
            List<ExtractedContentEntity> sheetRows,
            List<PumpCandidateDraft> drafts,
            List<PendingWarning> warnings,
            List<PumpCandidateDraft> activeSectionPumps) {
        if (sheetRows.isEmpty()) {
            return;
        }
        List<TableRowWrapper> wrappedRows = new ArrayList<>();
        for (ExtractedContentEntity rowEntity : sheetRows) {
            List<String> cells = readExcelCellsAsRow(rowEntity);
            if (!cells.isEmpty()) {
                wrappedRows.add(new TableRowWrapper(cells, rowEntity.getSourceReference()));
            }
        }
        if (wrappedRows.isEmpty()) {
            return;
        }
        Short precedence = sheetRows.get(0).getDocument().getPrecedenceRank();
        BigDecimal confidence = new BigDecimal("0.9000");
        processStructuredTable(wrappedRows, drafts, warnings, activeSectionPumps, precedence, confidence);
    }

    private void processStructuredTable(
            List<TableRowWrapper> rows,
            List<PumpCandidateDraft> drafts,
            List<PendingWarning> warnings,
            List<PumpCandidateDraft> activeSectionPumps,
            Short precedence,
            BigDecimal confidence) {
        // 1. Check if this is a Transposed Multi-Pump table (Parameter | [Unit] | Pump1 | Pump2 ...)
        if (rows.size() >= 2 && isTransposedMultiPumpTable(rows)) {
            processTransposedMultiPumpTable(rows, drafts, activeSectionPumps, precedence, confidence);
            return;
        }

        // 2. Check if there is a Row-Per-Pump header within first few rows
        int headerIdx = findRowPerPumpHeaderIndex(rows);
        if (headerIdx >= 0) {
            processRowPerPumpTable(rows, headerIdx, drafts, activeSectionPumps, precedence, confidence);
            return;
        }

        // 3. Otherwise treat as Key-Value Specification Datasheet Table if col 0 looks like parameter names
        if (isKeyValueTable(rows)) {
            processKeyValueTable(rows, drafts, warnings, activeSectionPumps, precedence, confidence);
        }
    }

    private boolean isTransposedMultiPumpTable(List<TableRowWrapper> rows) {
        List<String> header = rows.get(0).cells();
        if (header.size() < 3) {
            return false;
        }
        String firstCol = header.get(0).toLowerCase(Locale.ROOT);
        boolean firstIsParamCol = firstCol.contains("param") || firstCol.contains("particular")
                || firstCol.contains("description") || firstCol.contains("spec");
        if (!firstIsParamCol) {
            return false;
        }
        int pumpHeaderCount = 0;
        for (int c = 1; c < header.size(); c++) {
            String h = header.get(c);
            if (h.equalsIgnoreCase("unit") || h.equalsIgnoreCase("units")) {
                continue;
            }
            ClassificationResult cls = classifierService.classify(h, h);
            if (cls.equipmentType() == EquipmentType.PUMP || PUMP_TAG_INLINE.matcher(h).find()) {
                pumpHeaderCount++;
            }
        }
        return pumpHeaderCount >= 2;
    }

    private void processTransposedMultiPumpTable(
            List<TableRowWrapper> rows,
            List<PumpCandidateDraft> drafts,
            List<PumpCandidateDraft> activeSectionPumps,
            Short precedence,
            BigDecimal confidence) {
        TableRowWrapper headerRow = rows.get(0);
        List<String> headers = headerRow.cells();
        int unitCol = -1;
        Map<Integer, PumpCandidateDraft> colToPump = new LinkedHashMap<>();

        for (int c = 1; c < headers.size(); c++) {
            String colHeader = headers.get(c).trim();
            String lower = colHeader.toLowerCase(Locale.ROOT);
            if (lower.equals("unit") || lower.equals("units")) {
                unitCol = c;
                continue;
            }
            if (colHeader.isBlank()) {
                continue;
            }
            ClassificationResult cls = classifierService.classify(colHeader, colHeader);
            if (cls.equipmentType() == EquipmentType.PUMP || PUMP_TAG_INLINE.matcher(colHeader).find()) {
                if (cls.equipmentType() != EquipmentType.PUMP) {
                    cls = new ClassificationResult(EquipmentType.PUMP, PumpCategory.PROCESS_GENERAL,
                            new BigDecimal("0.7500"), false, "Transposed pump column header");
                }
                PumpCandidateDraft pump = findOrCreatePump(
                        drafts,
                        extractPumpNameFromText(colHeader),
                        extractInlineTag(colHeader),
                        cls,
                        extractConfiguration(colHeader),
                        headerRow.sourceRef()
                );
                colToPump.put(c, pump);
                if (!activeSectionPumps.contains(pump)) {
                    activeSectionPumps.add(pump);
                }
            }
        }

        for (int r = 1; r < rows.size(); r++) {
            TableRowWrapper row = rows.get(r);
            List<String> cells = row.cells();
            if (cells.isEmpty()) {
                continue;
            }
            String paramLabel = cells.get(0).trim();
            if (paramLabel.isBlank()) {
                continue;
            }
            String explicitUnit = (unitCol >= 0 && unitCol < cells.size()) ? cells.get(unitCol).trim() : null;

            for (Map.Entry<Integer, PumpCandidateDraft> entry : colToPump.entrySet()) {
                int colIdx = entry.getKey();
                if (colIdx >= cells.size()) {
                    continue;
                }
                String rawVal = cells.get(colIdx).trim();
                String evidence = paramLabel + ": " + rawVal + (explicitUnit != null && !explicitUnit.isBlank() ? " " + explicitUnit : "");
                applyKeyValueToPump(entry.getValue(), paramLabel, explicitUnit, rawVal, evidence, row.sourceRef(), precedence, confidence);
            }
        }
    }

    private int findRowPerPumpHeaderIndex(List<TableRowWrapper> rows) {
        int limit = Math.min(rows.size(), 4);
        for (int r = 0; r < limit; r++) {
            List<String> cells = rows.get(r).cells();
            if (cells.size() < 2) {
                continue;
            }
            int headerHits = 0;
            boolean hasItemOrDesc = false;
            for (String cell : cells) {
                String lower = cell.toLowerCase(Locale.ROOT).trim();
                if (lower.matches(".*\\b(equipment|description|item|service|pump\\s*name|particulars)\\b.*")) {
                    hasItemOrDesc = true;
                    headerHits++;
                } else if (lower.matches(".*\\b(tag|qty|quantity|nos|flow|capacity|discharge|head|tdh|power|kw|hp|rpm|speed|voltage|material|moc|type)\\b.*")) {
                    headerHits++;
                }
            }
            if (hasItemOrDesc && headerHits >= 2) {
                return r;
            }
        }
        return -1;
    }

    private void processRowPerPumpTable(
            List<TableRowWrapper> rows,
            int headerIdx,
            List<PumpCandidateDraft> drafts,
            List<PumpCandidateDraft> activeSectionPumps,
            Short precedence,
            BigDecimal confidence) {
        List<String> headers = rows.get(headerIdx).cells();
        int tagCol = -1;
        int descCol = -1;
        int qtyCol = -1;
        int typeCol = -1;
        List<Integer> paramCols = new ArrayList<>();

        for (int c = 0; c < headers.size(); c++) {
            String lower = headers.get(c).toLowerCase(Locale.ROOT).trim();
            if (lower.matches(".*\\b(sr\\.?\\s*no|sl\\.?\\s*no|s\\.?\\s*no)\\b.*")) {
                continue;
            }
            if (tagCol < 0 && lower.matches(".*\\b(tag|tag\\s*no|equipment\\s*no|item\\s*code)\\b.*")) {
                tagCol = c;
            } else if (descCol < 0 && lower.matches(".*\\b(equipment|description|service|pump\\s*name|item|particulars)\\b.*")) {
                descCol = c;
            } else if (qtyCol < 0 && lower.matches(".*\\b(qty|quantity|nos|no\\.\\s*of)\\b.*")) {
                qtyCol = c;
            } else if (typeCol < 0 && lower.matches(".*\\b(pump\\s*type|type|configuration)\\b.*")) {
                typeCol = c;
            } else if (!lower.isBlank()) {
                paramCols.add(c);
            }
        }

        for (int r = headerIdx + 1; r < rows.size(); r++) {
            TableRowWrapper row = rows.get(r);
            List<String> cells = row.cells();
            if (cells.isEmpty()) {
                continue;
            }

            String desc = (descCol >= 0 && descCol < cells.size()) ? cells.get(descCol).trim() : "";
            String tag = (tagCol >= 0 && tagCol < cells.size()) ? cells.get(tagCol).trim() : "";
            String typeVal = (typeCol >= 0 && typeCol < cells.size()) ? cells.get(typeCol).trim() : "";
            String rowJoined = String.join(" ", cells);

            String subject = (desc + " " + typeVal).trim();
            if (subject.isBlank()) {
                subject = rowJoined;
            }

            ClassificationResult cls = classifierService.classify(subject, rowJoined);
            if (cls.equipmentType() != EquipmentType.PUMP) {
                continue;
            }

            String resolvedName = !desc.isBlank() ? desc : extractPumpNameFromText(rowJoined);
            String resolvedTag = cleanTagValue(tag);
            if (resolvedTag == null) {
                resolvedTag = extractInlineTag(rowJoined);
            }

            PumpCandidateDraft draft = findOrCreatePump(
                    drafts,
                    resolvedName,
                    resolvedTag,
                    cls,
                    !typeVal.isBlank() ? typeVal : extractConfiguration(rowJoined),
                    row.sourceRef()
            );
            if (!activeSectionPumps.contains(draft)) {
                activeSectionPumps.add(draft);
            }

            if (qtyCol >= 0 && qtyCol < cells.size()) {
                String qtyRaw = cells.get(qtyCol).trim();
                QuantityInterpretation qty = quantityService.extract(qtyRaw);
                if (qty.status() != ExtractionValueStatus.NOT_STATED) {
                    draft.getQuantities().add(toQuantityObservation(qty, row.sourceRef(), precedence, confidence));
                }
            }

            for (int c : paramCols) {
                if (c >= cells.size()) {
                    continue;
                }
                String label = headers.get(c).trim();
                String val = cells.get(c).trim();
                if (val.isBlank()) {
                    continue;
                }
                applyKeyValueToPump(draft, label, null, val, label + ": " + val, row.sourceRef(), precedence, confidence);
            }
        }
    }

    private boolean isKeyValueTable(List<TableRowWrapper> rows) {
        int knownMatches = 0;
        for (TableRowWrapper row : rows) {
            List<String> cells = row.cells();
            if (cells.size() >= 2) {
                String label = stripRowNumberPrefix(cells);
                if (isLikelyParameterKey(label) || isIdentityRowLabel(label)) {
                    knownMatches++;
                }
            }
        }
        return knownMatches >= 2;
    }

    private void processKeyValueTable(
            List<TableRowWrapper> rows,
            List<PumpCandidateDraft> drafts,
            List<PendingWarning> warnings,
            List<PumpCandidateDraft> activeSectionPumps,
            Short precedence,
            BigDecimal confidence) {
        String inlineName = null;
        String inlineTag = null;
        String inlineType = null;

        for (TableRowWrapper row : rows) {
            List<String> cells = row.cells();
            if (cells.size() < 2) {
                continue;
            }
            int labelIdx = startsWithRowIndex(cells) ? 1 : 0;
            if (labelIdx + 1 >= cells.size()) {
                continue;
            }
            String label = cells.get(labelIdx).trim().toLowerCase(Locale.ROOT);
            String val = cells.get(cells.size() - 1).trim();
            if (label.contains("pump name") || label.contains("service") || label.equals("equipment") || label.equals("item")) {
                inlineName = val;
            } else if (label.contains("tag")) {
                inlineTag = cleanTagValue(val);
            } else if (label.contains("pump type") || label.equals("type") || label.contains("configuration")) {
                inlineType = val;
            }
        }

        PumpCandidateDraft target = null;
        if (inlineName != null || inlineTag != null) {
            String subject = (inlineName != null ? inlineName : "") + " " + (inlineType != null ? inlineType : "");
            ClassificationResult cls = classifierService.classify(subject.trim(), subject + " " + flattenRows(rows));
            if (cls.equipmentType() != EquipmentType.PUMP && inlineName != null) {
                return;
            }
            target = findOrCreatePump(
                    drafts,
                    inlineName != null ? inlineName : "Pump " + inlineTag,
                    inlineTag,
                    cls,
                    inlineType,
                    rows.get(0).sourceRef()
            );
            if (!activeSectionPumps.contains(target)) {
                activeSectionPumps.add(target);
            }
        } else if (activeSectionPumps.size() == 1) {
            target = activeSectionPumps.get(0);
        } else {
            String msg = activeSectionPumps.isEmpty()
                    ? "Parameter datasheet table has no identifiable pump heading, name, or tag; association preserved as ambiguous."
                    : "Parameter datasheet table appears in a section with multiple active pumps (" + activeSectionPumps.size() + "); association ambiguous.";
            warnings.add(new PendingWarning(
                    WarningSeverity.WARNING,
                    WarningType.AMBIGUOUS_ASSOCIATION,
                    null,
                    msg,
                    Map.of("row_count", rows.size(), "sample_text", flattenRows(rows).substring(0, Math.min(200, flattenRows(rows).length()))),
                    rows.get(0).sourceRef(),
                    null
            ));
            return;
        }

        for (TableRowWrapper row : rows) {
            List<String> cells = row.cells();
            int labelIdx = startsWithRowIndex(cells) ? 1 : 0;
            if (labelIdx + 1 >= cells.size()) {
                continue;
            }
            String label = cells.get(labelIdx).trim();
            String lower = label.toLowerCase(Locale.ROOT);
            if (lower.equals("parameter") || lower.equals("description") || lower.equals("particulars")) {
                continue;
            }
            if (isIdentityRowLabel(label)) {
                continue;
            }
            String unit = (cells.size() - labelIdx >= 3) ? cells.get(labelIdx + 1).trim() : null;
            String value = cells.get(cells.size() - 1).trim();
            String evidence = label + (unit != null && !unit.isBlank() ? " (" + unit + ")" : "") + ": " + value;
            applyKeyValueToPump(target, label, unit, value, evidence, row.sourceRef(), precedence, confidence);
        }
    }

    private PumpCandidateDraft resolveKeyValueTarget(
            List<String> kvLines,
            List<PumpCandidateDraft> activeSectionPumps,
            PumpCandidateDraft sectionNewPump,
            List<PumpCandidateDraft> drafts,
            SourceReferenceEntity sr,
            Short precedence,
            BigDecimal confidence,
            List<PendingWarning> warnings) {
        if (sectionNewPump != null && activeSectionPumps.size() == 1) {
            return sectionNewPump;
        }
        if (activeSectionPumps.size() == 1) {
            return activeSectionPumps.get(0);
        }

        // Check if the key-value block itself states Pump Name / Tag
        String name = null;
        String tag = null;
        for (String line : kvLines) {
            Matcher m = KEY_VALUE_LINE.matcher(line);
            if (m.matches()) {
                String k = m.group(1).trim().toLowerCase(Locale.ROOT);
                String v = m.group(2).trim();
                if (k.contains("pump name") || k.equals("equipment") || k.equals("service")) {
                    name = v;
                } else if (k.contains("tag")) {
                    tag = cleanTagValue(v);
                }
            }
        }
        if (name != null || tag != null) {
            ClassificationResult cls = classifierService.classify(name != null ? name : "", String.join(" ", kvLines));
            if (cls.equipmentType() == EquipmentType.PUMP) {
                PumpCandidateDraft draft = findOrCreatePump(drafts, name != null ? name : "Pump " + tag, tag, cls, null, sr);
                activeSectionPumps.add(draft);
                return draft;
            }
            return null;
        }

        warnings.add(new PendingWarning(
                WarningSeverity.WARNING,
                WarningType.AMBIGUOUS_ASSOCIATION,
                null,
                activeSectionPumps.isEmpty()
                        ? "Extracted parameter lines could not be linked to an identified pump."
                        : "Extracted parameter lines occur in a multi-pump context without clear pump disambiguation.",
                Map.of("lines", kvLines),
                sr,
                null
        ));
        return null;
    }

    private void applyKeyValueToPump(
            PumpCandidateDraft draft,
            String rawLabel,
            String explicitUnit,
            String rawValue,
            String evidence,
            SourceReferenceEntity sr,
            Short precedence,
            BigDecimal confidence) {
        String lowerLabel = rawLabel.toLowerCase(Locale.ROOT).trim();
        if (lowerLabel.equals("qty") || lowerLabel.equals("quantity") || lowerLabel.contains("no. of pumps") || lowerLabel.contains("number of pumps")) {
            QuantityInterpretation qty = quantityService.extract(rawValue);
            if (qty.status() != ExtractionValueStatus.NOT_STATED) {
                draft.getQuantities().add(toQuantityObservation(qty, sr, precedence, confidence));
            }
            return;
        }
        if (lowerLabel.contains("special requirement") || lowerLabel.contains("remarks") || lowerLabel.contains("testing")) {
            if (!rawValue.isBlank() && !rawValue.equalsIgnoreCase("not stated") && !rawValue.equals("-")) {
                draft.addSpecialRequirement(rawValue);
            }
        }

        CanonicalParameter canonical = aliasRegistry.resolve(rawLabel);
        NormalizedParameterValue norm = unitNormalizationService.normalize(
                canonical.canonicalName(), rawValue, explicitUnit);

        draft.addParameter(new ExtractedParameterObservation(
                canonical.group(),
                canonical.canonicalName(),
                canonical.displayLabel(),
                norm.rawValue(),
                norm.normalizedValue(),
                norm.normalizedNumeric(),
                norm.unitOriginal(),
                norm.unitNormalized(),
                norm.status(),
                confidence,
                sr,
                precedence,
                evidence,
                norm.interpretationNotes(),
                norm.unitWarning()
        ));
    }

    private void extractInlineParametersFromProse(
            String sentence,
            PumpCandidateDraft draft,
            SourceReferenceEntity sr,
            Short precedence,
            BigDecimal confidence) {
        Matcher flow = INLINE_FLOW.matcher(sentence);
        if (flow.find()) {
            addInlineParam(draft, ParameterGroup.HYDRAULIC, "flow_rate", "Flow Rate",
                    flow.group(1) + " " + flow.group(2), sentence, sr, precedence, confidence);
        }
        Matcher head = INLINE_HEAD.matcher(sentence);
        if (head.find()) {
            String num = head.group(1) != null ? head.group(1) : head.group(3);
            String unit = head.group(2) != null ? head.group(2) : head.group(4);
            addInlineParam(draft, ParameterGroup.HYDRAULIC, "total_head", "Total Head",
                    num + " " + unit, sentence, sr, precedence, confidence);
        }
        Matcher power = INLINE_POWER.matcher(sentence);
        if (power.find()) {
            addInlineParam(draft, ParameterGroup.ELECTRICAL, "motor_power", "Motor Power",
                    power.group(1) + " " + power.group(2), sentence, sr, precedence, confidence);
        }
        Matcher speed = INLINE_SPEED.matcher(sentence);
        if (speed.find()) {
            addInlineParam(draft, ParameterGroup.MECHANICAL, "speed", "Speed",
                    speed.group(1) + " " + speed.group(2), sentence, sr, precedence, confidence);
        }
        Matcher voltage = INLINE_VOLTAGE.matcher(sentence);
        if (voltage.find()) {
            addInlineParam(draft, ParameterGroup.ELECTRICAL, "voltage", "Voltage",
                    voltage.group(1) + " " + voltage.group(2), sentence, sr, precedence, confidence);
        }
        Matcher freq = INLINE_FREQ.matcher(sentence);
        if (freq.find()) {
            addInlineParam(draft, ParameterGroup.ELECTRICAL, "frequency", "Frequency",
                    freq.group(1) + " " + freq.group(2), sentence, sr, precedence, confidence);
        }
    }

    private void addInlineParam(
            PumpCandidateDraft draft,
            ParameterGroup group,
            String canonicalName,
            String label,
            String rawValue,
            String evidence,
            SourceReferenceEntity sr,
            Short precedence,
            BigDecimal confidence) {
        NormalizedParameterValue norm = unitNormalizationService.normalize(canonicalName, rawValue, null);
        draft.addParameter(new ExtractedParameterObservation(
                group,
                canonicalName,
                label,
                norm.rawValue(),
                norm.normalizedValue(),
                norm.normalizedNumeric(),
                norm.unitOriginal(),
                norm.unitNormalized(),
                norm.status(),
                confidence,
                sr,
                precedence,
                evidence,
                norm.interpretationNotes(),
                norm.unitWarning()
        ));
    }

    private void extractSpecialRequirements(String text, PumpCandidateDraft draft) {
        if (SPECIAL_REQ_PATTERN.matcher(text).find()) {
            draft.addSpecialRequirement(text.length() > 300 ? text.substring(0, 300) : text);
        }
    }

    private PumpCandidateDraft findOrCreatePump(
            List<PumpCandidateDraft> drafts,
            String rawName,
            String tag,
            ClassificationResult cls,
            String configuration,
            SourceReferenceEntity sr) {
        String cleanName = cleanPumpName(rawName);
        String cleanTag = cleanTagValue(tag);

        for (PumpCandidateDraft existing : drafts) {
            if (cleanTag != null && cleanTag.equalsIgnoreCase(existing.getPumpTag())) {
                if (existing.getPumpCategory() == PumpCategory.PROCESS_GENERAL && cls.pumpCategory() != PumpCategory.PROCESS_GENERAL) {
                    existing.setPumpCategory(cls.pumpCategory());
                }
                if (existing.getConfiguration() == null && configuration != null) {
                    existing.setConfiguration(configuration);
                }
                return existing;
            }
            if (cleanTag == null && existing.getPumpTag() == null && namesMatch(existing.getPumpName(), cleanName)) {
                return existing;
            }
            if (cleanTag != null && existing.getPumpTag() == null && namesMatch(existing.getPumpName(), cleanName)) {
                existing.setPumpTag(cleanTag);
                return existing;
            }
        }

        PumpCandidateDraft created = new PumpCandidateDraft(
                cleanName,
                cleanTag,
                cls.pumpCategory(),
                configuration,
                cls.confidence(),
                cls.evidence(),
                cls.uncertain(),
                sr
        );
        drafts.add(created);
        return created;
    }

    private boolean namesMatch(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        String na = a.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", "").replaceAll("\\bs\\b", "").trim();
        String nb = b.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", "").replaceAll("\\bs\\b", "").trim();
        return !na.isEmpty() && na.equals(nb);
    }

    private ExtractedQuantityObservation toQuantityObservation(
            QuantityInterpretation qty,
            SourceReferenceEntity sr,
            Short precedence,
            BigDecimal confidence) {
        return new ExtractedQuantityObservation(
                qty.totalQuantity(),
                qty.workingCount(),
                qty.standbyCount(),
                qty.status(),
                qty.sourceWording(),
                sr,
                precedence,
                confidence,
                qty.conflictNote()
        );
    }

    private BigDecimal effectiveSegmentConfidence(ExtractedContentEntity segment, BigDecimal defaultConf) {
        BigDecimal srConf = segment.getSourceReference().getExtractionConfidence();
        return srConf != null ? srConf : defaultConf;
    }

    private String extractInlineTag(String text) {
        Matcher m = PUMP_TAG_INLINE.matcher(text);
        return m.find() ? cleanTagValue(m.group(1)) : null;
    }

    private String cleanTagValue(String tag) {
        if (tag == null) {
            return null;
        }
        String t = tag.trim();
        if (t.isEmpty() || t.equals("-") || t.equalsIgnoreCase("n/a") || t.equalsIgnoreCase("not stated")) {
            return null;
        }
        return t;
    }

    private String extractPumpNameFromText(String text) {
        String cleaned = text.replaceAll("^\\s*\\d+(?:\\.\\d+)*\\.?\\s*", "")
                .replaceAll("\\([^)]*\\)", " ")
                .replaceAll("\\s+", " ")
                .trim();
        Pattern p = Pattern.compile("([A-Za-z0-9/\\-]+(?:\\s+[A-Za-z0-9/\\-]+){0,4}\\s+pump(?:s|\\s+set(?:s)?)?)", Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(cleaned);
        if (m.find()) {
            String candidate = m.group(1).trim();
            candidate = candidate.replaceFirst("(?i)^(?:supply|installation|of|and|for|the|nos\\.?|\\d+|working|standby|duty|sets?|units?)\\s+", "").trim();
            if (!candidate.isBlank()) {
                return candidate;
            }
        }
        return cleaned.length() > 120 ? cleaned.substring(0, 120) : cleaned;
    }

    private String cleanPumpName(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Unnamed Pump";
        }
        String s = raw.replaceAll("\\s+", " ").trim();
        return s.length() > 256 ? s.substring(0, 256) : s;
    }

    private String extractConfiguration(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("horizontal split case") || lower.contains("split-case")) {
            return "Horizontal Split Case";
        }
        if (lower.contains("vertical turbine")) {
            return "Vertical Turbine";
        }
        if (lower.contains("end suction")) {
            return "Horizontal End Suction";
        }
        if (lower.contains("submersible")) {
            return "Submersible";
        }
        if (lower.contains("multistage")) {
            return "Multistage";
        }
        return null;
    }

    private boolean isLikelyParameterKey(String label) {
        String lower = label.toLowerCase(Locale.ROOT).trim();
        if (lower.isEmpty() || lower.length() > 60) {
            return false;
        }
        return aliasRegistry.isKnownParameterLabel(lower)
                || lower.equals("qty")
                || lower.equals("quantity")
                || lower.contains("no. of pumps")
                || lower.contains("special requirement")
                || lower.contains("noise")
                || lower.contains("baseplate")
                || lower.contains("coupling")
                || lower.contains("standard");
    }

    private boolean isIdentityRowLabel(String label) {
        String lower = label.toLowerCase(Locale.ROOT).trim();
        return lower.contains("pump name") || lower.contains("tag") || lower.equals("equipment")
                || lower.equals("service") || lower.contains("pump type") || lower.equals("item");
    }

    private boolean startsWithRowIndex(List<String> cells) {
        return cells.size() >= 3 && cells.get(0).trim().matches("^\\d{1,3}\\.?$");
    }

    private String stripRowNumberPrefix(List<String> cells) {
        int idx = startsWithRowIndex(cells) ? 1 : 0;
        return idx < cells.size() ? cells.get(idx).trim() : "";
    }

    private String flattenRows(List<TableRowWrapper> rows) {
        StringBuilder sb = new StringBuilder();
        for (TableRowWrapper r : rows) {
            if (!sb.isEmpty()) {
                sb.append("; ");
            }
            sb.append(String.join(" ", r.cells()));
        }
        return sb.toString();
    }

    private List<List<String>> readPdfTableRows(ExtractedContentEntity segment) {
        if (segment.getStructuredPayload() == null || segment.getStructuredPayload().isBlank()) {
            return List.of();
        }
        try {
            Map<String, Object> payload = objectMapper.readValue(
                    segment.getStructuredPayload(), new TypeReference<>() {});
            Object rowsObj = payload.get("rows");
            if (!(rowsObj instanceof List<?> rawRows)) {
                return List.of();
            }
            List<List<String>> result = new ArrayList<>();
            for (Object rowObj : rawRows) {
                if (rowObj instanceof List<?> rawCells) {
                    result.add(rawCells.stream().map(c -> c == null ? "" : c.toString().trim()).toList());
                }
            }
            return result;
        } catch (Exception ex) {
            log.warn("Could not parse PDF table payload for segment {}: {}", segment.getId(), ex.getMessage());
            return List.of();
        }
    }

    private List<String> readExcelCellsAsRow(ExtractedContentEntity segment) {
        if (segment.getStructuredPayload() == null || segment.getStructuredPayload().isBlank()) {
            return List.of();
        }
        try {
            Map<String, Object> payload = objectMapper.readValue(
                    segment.getStructuredPayload(), new TypeReference<>() {});
            Object cellsObj = payload.get("cells");
            if (!(cellsObj instanceof List<?> rawCells)) {
                return List.of();
            }
            int maxCol = 0;
            Map<Integer, String> byCol = new LinkedHashMap<>();
            for (Object obj : rawCells) {
                if (obj instanceof Map<?, ?> cellMap) {
                    Object colIdxObj = cellMap.get("column_index");
                    Object valObj = cellMap.get("display_value");
                    if (colIdxObj instanceof Number num) {
                        int col = num.intValue();
                        maxCol = Math.max(maxCol, col);
                        byCol.put(col, valObj != null ? valObj.toString().trim() : "");
                    }
                }
            }
            List<String> row = new ArrayList<>(maxCol);
            for (int c = 1; c <= maxCol; c++) {
                row.add(byCol.getOrDefault(c, ""));
            }
            return row;
        } catch (Exception ex) {
            log.warn("Could not parse Excel row payload for segment {}: {}", segment.getId(), ex.getMessage());
            return List.of();
        }
    }

    private record TableRowWrapper(List<String> cells, SourceReferenceEntity sourceRef) {
    }

    public record ExtractionRunOutput(
            List<PumpCandidateDraft> drafts,
            List<PendingWarning> warnings
    ) {
    }
}

package com.analyzertensor.tis.export;

import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.ReportStatus;
import com.analyzertensor.tis.common.exception.ReportExportException;
import com.analyzertensor.tis.export.PdfLayoutWriter.TableColumn;
import com.analyzertensor.tis.reporting.TenderReport;
import com.analyzertensor.tis.reporting.TenderReport.DocumentInventoryItem;
import com.analyzertensor.tis.reporting.TenderReport.ExtractionSummary;
import com.analyzertensor.tis.reporting.TenderReport.ReportAmendment;
import com.analyzertensor.tis.reporting.TenderReport.ReportBidCondition;
import com.analyzertensor.tis.reporting.TenderReport.ReportCorrigendum;
import com.analyzertensor.tis.reporting.TenderReport.ReportDocumentRequirement;
import com.analyzertensor.tis.reporting.TenderReport.ReportPump;
import com.analyzertensor.tis.reporting.TenderReport.ReportPumpParameter;
import com.analyzertensor.tis.reporting.TenderReport.ReportQuantity;
import com.analyzertensor.tis.reporting.TenderReport.ReportResolutionDecision;
import com.analyzertensor.tis.reporting.TenderReport.ReportSourceCoordinates;
import com.analyzertensor.tis.reporting.TenderReport.ReportSourceSummary;
import com.analyzertensor.tis.reporting.TenderReport.ReportValue;
import com.analyzertensor.tis.reporting.TenderReport.ReportWarning;
import com.analyzertensor.tis.reporting.TenderReport.TenderOverview;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import org.springframework.stereotype.Component;

/**
 * Renders a {@link TenderReport} into a structured, multi-page, readable PDF report using Apache PDFBox
 * while strictly distinguishing effective values from superseded, conflicting, and withdrawn items.
 */
@Component
public class PdfReportExporter implements ReportExporter {

    private static final Set<BidConditionCategory> FINANCIAL_AND_SUBMISSION_CATEGORIES = EnumSet.of(
            BidConditionCategory.EMD,
            BidConditionCategory.TENDER_FEE,
            BidConditionCategory.BID_VALIDITY,
            BidConditionCategory.SUBMISSION_DEADLINE,
            BidConditionCategory.PRE_BID,
            BidConditionCategory.CLARIFICATION
    );

    @Override
    public ExportFormat format() {
        return ExportFormat.PDF;
    }

    @Override
    public void writeExport(TenderReport report, OutputStream outputStream) {
        TenderOverview overview = report.tenderOverview();
        String refLabel = nonBlankOr(overview.tenderReferenceNumber(), overview.tenderId().toString());
        String title = nonBlankOr(overview.title(), "Untitled Tender Workspace");

        try (PdfLayoutWriter pdf = new PdfLayoutWriter(
                "Tender Intelligence Report - " + refLabel,
                "Consolidated Tender Intelligence and Requirement Extraction Report")) {

            renderCoverAndStatus(pdf, report, overview, refLabel, title);
            renderTenderOverview(pdf, overview);
            renderExtractionSummary(pdf, report.extractionSummary());
            renderDocumentInventory(pdf, report.documentInventory());
            renderPumpRequirements(pdf, report.pumpRequirements());
            renderBidConditionsSections(pdf, report);
            renderCorrigendumHistory(pdf, report);
            renderConflictsSection(pdf, report);
            renderValidationWarnings(pdf, report.validationWarnings());
            renderTraceabilitySummary(pdf, report);

            pdf.finishAndWrite(
                    outputStream,
                    "Tender Intelligence Report | Ref: " + refLabel + " | Status: " + report.reportStatus(),
                    "Tender Intelligence System | Schema v" + report.schemaVersion() + " | Generated " + report.generatedAt()
            );
        } catch (IOException ex) {
            throw new ReportExportException(
                    "Failed to render PDF report for tender " + overview.tenderId(), ex);
        }
    }

    private void renderCoverAndStatus(
            PdfLayoutWriter pdf,
            TenderReport report,
            TenderOverview overview,
            String refLabel,
            String title) throws IOException {
        pdf.drawCoverBanner(
                "TENDER INTELLIGENCE & REQUIREMENT EXTRACTION REPORT",
                title + " | Ref: " + refLabel,
                "Report Status: " + report.reportStatus() + "   |   Schema Version: " + report.schemaVersion()
                        + "   |   Generated: " + report.generatedAt()
        );

        ReportStatus status = report.reportStatus();
        switch (status) {
            case COMPLETE -> pdf.drawCalloutBox(
                    "REPORT STATUS: COMPLETE",
                    "All uploaded documents were processed cleanly with zero unresolved conflicts. "
                            + "Only EFFECTIVE values represent active requirements; historical, superseded, "
                            + "and withdrawn entries remain isolated below for full audit traceability.",
                    PdfLayoutWriter.GREEN_BG,
                    PdfLayoutWriter.GREEN_TEXT
            );
            case PARTIAL -> pdf.drawCalloutBox(
                    "REPORT STATUS: PARTIAL / REQUIRES REVIEW",
                    "Extraction or resolution is incomplete (pending/failed documents or unresolved equal-precedence conflicts exist). "
                            + "Do not treat this report as a final complete specification without reviewing Document Inventory, "
                            + "Conflicts & Unresolved Ambiguities, and Validation Warnings.",
                    PdfLayoutWriter.AMBER_BG,
                    PdfLayoutWriter.AMBER_TEXT
            );
            case PROCESSING -> pdf.drawCalloutBox(
                    "REPORT STATUS: PROCESSING IN PROGRESS",
                    "Document processing or extraction is currently active. Persisted results shown below represent a partial snapshot "
                            + "as of generation time.",
                    PdfLayoutWriter.AMBER_BG,
                    PdfLayoutWriter.AMBER_TEXT
            );
            case FAILED -> pdf.drawCalloutBox(
                    "REPORT STATUS: FAILED / INCOMPLETE",
                    "Tender processing or uploaded document processing failed. Verify document errors and validation warnings before relying on any extracted values.",
                    PdfLayoutWriter.RED_BG,
                    PdfLayoutWriter.RED_TEXT
            );
        }

        pdf.drawKeyValueGrid(List.of(
                new String[]{"Tender ID", String.valueOf(overview.tenderId())},
                new String[]{"Reference Number", nonBlankOr(overview.tenderReferenceNumber(), "Not extracted")},
                new String[]{"Tender Title", title},
                new String[]{"Issuing Authority", nonBlankOr(overview.issuingAuthority(), "Not extracted")},
                new String[]{"Tender Lifecycle Status", String.valueOf(overview.tenderStatus())},
                new String[]{"Processing Stage", nonBlankOr(overview.processingStage(), "Not started")},
                new String[]{"Report Status", String.valueOf(report.reportStatus())},
                new String[]{"Generated Timestamp (UTC)", String.valueOf(report.generatedAt())}
        ));
    }

    private void renderTenderOverview(PdfLayoutWriter pdf, TenderOverview o) throws IOException {
        pdf.drawSectionHeading("1. Tender Overview & Key Schedule");
        List<String> pubDates = safeList(o.publicationDates());
        pdf.drawKeyValueGrid(List.of(
                new String[]{"Publication Dates", pubDates.isEmpty() ? "Not extracted" : String.join(", ", pubDates)},
                new String[]{"Submission Deadline", nonBlankOr(o.submissionDeadline(), "Not extracted / Pending")},
                new String[]{"Technical Bid Opening", nonBlankOr(o.technicalBidOpeningDate(), "Not specified")},
                new String[]{"Financial Bid Opening", nonBlankOr(o.financialBidOpeningDate(), "Not specified")},
                new String[]{"Pre-Bid Meeting Date", nonBlankOr(o.preBidMeetingDate(), "Not specified")},
                new String[]{"Clarification Deadline", nonBlankOr(o.clarificationDeadline(), "Not specified")},
                new String[]{"Workspace Created / Updated", o.createdAt() + " / " + o.updatedAt()},
                new String[]{"Processing Completed At", o.completedAt() != null ? o.completedAt().toString() : "Not completed"}
        ));
    }

    private void renderExtractionSummary(PdfLayoutWriter pdf, ExtractionSummary s) throws IOException {
        pdf.drawSectionHeading("2. Processing & Extraction Summary");
        List<TableColumn> cols = List.of(
                new TableColumn("Metric", 190f),
                new TableColumn("Count", 71f),
                new TableColumn("Metric", 191f),
                new TableColumn("Count", 71.28f)
        );
        pdf.drawTable(cols, List.of(
                List.of("Total Uploaded Documents", String.valueOf(s.totalUploadedDocuments()),
                        "Identified Pumps (Active / Withdrawn)", s.identifiedPumps() + " (" + s.activePumps() + " / " + s.withdrawnPumps() + ")"),
                List.of("Processed Documents", String.valueOf(s.processedDocuments()),
                        "Extracted Pump Parameters", String.valueOf(s.extractedPumpParameters())),
                List.of("Pending Documents", String.valueOf(s.pendingDocuments()),
                        "Extracted Bid Conditions", String.valueOf(s.extractedBidConditions())),
                List.of("Failed / Rejected Documents", String.valueOf(s.failedDocuments()),
                        "Required Submission Documents", String.valueOf(s.requiredDocumentsCount())),
                List.of("Corrigenda / Amendments", s.corrigendaIdentified() + " / " + s.amendmentsParsed(),
                        "Resolution Decisions", String.valueOf(s.resolutionDecisionsCount())),
                List.of("Unresolved Conflicts", String.valueOf(s.unresolvedConflicts()),
                        "Validation Warnings (Critical)", s.validationWarnings() + " (" + s.criticalWarnings() + " critical)")
        ));
    }

    private void renderDocumentInventory(PdfLayoutWriter pdf, List<DocumentInventoryItem> rawDocs) throws IOException {
        List<DocumentInventoryItem> docs = safeList(rawDocs);
        pdf.drawSectionHeading("3. Document Inventory");
        if (docs.isEmpty()) {
            pdf.drawMutedParagraph("No documents have been uploaded to this tender workspace.");
            return;
        }
        List<TableColumn> cols = List.of(
                new TableColumn("#", 22f),
                new TableColumn("Filename", 130f),
                new TableColumn("Role & Rank", 92f),
                new TableColumn("Ingestion / Processing / Extraction", 118f),
                new TableColumn("Metrics", 74f),
                new TableColumn("Errors / Warnings", 87.28f)
        );
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < docs.size(); i++) {
            DocumentInventoryItem d = docs.get(i);
            String roleRank = (d.documentRole() != null ? d.documentRole().name() : "UNKNOWN")
                    + (d.precedenceRank() != null ? " (Rank " + d.precedenceRank() + ")" : "")
                    + (d.corrigendumSequence() != null ? " Seq #" + d.corrigendumSequence() : "");
            String statuses = d.ingestionStatus() + " / " + d.processingStatus() + " / " + d.extractionStatus();
            String metrics = "Pages: " + (d.pageCount() != null ? d.pageCount() : "-")
                    + ", Sheets: " + (d.sheetCount() != null ? d.sheetCount() : "-")
                    + ", Segs: " + d.extractedSegmentCount()
                    + (d.ocrUsed() ? ", OCR" : "");
            StringJoiner notes = new StringJoiner("\n");
            if (d.failureReason() != null && !d.failureReason().isBlank()) {
                notes.add("Failure: " + d.failureReason());
            }
            if (d.processingError() != null && !d.processingError().isBlank()) {
                notes.add("Error: " + d.processingError());
            }
            if (d.relevantWarnings() != null && !d.relevantWarnings().isEmpty()) {
                notes.add("Warnings: " + d.relevantWarnings().size());
            }
            rows.add(List.of(
                    String.valueOf(i + 1),
                    d.originalFilename(),
                    roleRank,
                    statuses,
                    metrics,
                    notes.length() > 0 ? notes.toString() : "None"
            ));
        }
        pdf.drawTable(cols, rows);
    }

    private void renderPumpRequirements(PdfLayoutWriter pdf, List<ReportPump> rawPumps) throws IOException {
        List<ReportPump> pumps = safeList(rawPumps);
        pdf.drawSectionHeading("4. Pump-Wise Technical Requirements");
        if (pumps.isEmpty()) {
            pdf.drawMutedParagraph("No pump requirements were identified in this tender.");
            return;
        }
        for (ReportPump p : pumps) {
            String header = p.pumpCode() + " - " + p.pumpName()
                    + (p.pumpTag() != null && !p.pumpTag().isBlank() ? " [Tag: " + p.pumpTag() + "]" : "")
                    + " | Category: " + p.pumpCategory()
                    + (p.active() ? " | Status: ACTIVE" : " | Status: WITHDRAWN (INACTIVE)");
            pdf.drawSubHeading(header);

            if (!p.active()) {
                pdf.drawIndentedParagraph(
                        0f, true, PdfLayoutWriter.RED_TEXT,
                        "[WITHDRAWN REQUIREMENT] This pump requirement was withdrawn/deleted and must not be treated as active.");
            }
            if (p.configuration() != null && !p.configuration().isBlank()) {
                pdf.drawParagraph("Configuration: " + p.configuration());
            }
            if (p.classificationEvidence() != null && !p.classificationEvidence().isBlank()) {
                pdf.drawMutedParagraph("Classification Confidence: " + p.classificationConfidence()
                        + " | Evidence: " + p.classificationEvidence());
            }
            pdf.drawMutedParagraph("Primary Source: " + formatSourceSummary(p.primarySource()));

            if (p.quantity() != null) {
                ReportQuantity q = p.quantity();
                List<TableColumn> qtyCols = List.of(
                        new TableColumn("Quantity (Total / W / S)", 110f),
                        new TableColumn("State", 75f),
                        new TableColumn("Effective Value", 110f),
                        new TableColumn("Historical / Superseded", 114f),
                        new TableColumn("Conflicting", 114.28f)
                );
                String qSummary = "Total: " + valOrDash(q.total())
                        + ", Working: " + valOrDash(q.working())
                        + ", Standby: " + valOrDash(q.standby())
                        + (q.sourceWording() != null ? "\nWording: " + q.sourceWording() : "");
                pdf.drawTable(qtyCols, List.of(List.of(
                        qSummary,
                        q.status() + " / " + q.resolutionStatus(),
                        formatSingleValue(q.effectiveValue(), "No active effective value"),
                        formatValueList(q.historicalValues()),
                        formatValueList(q.conflictingValues())
                )));
            }

            List<ReportPumpParameter> params = safeList(p.parameters());
            if (params.isEmpty()) {
                pdf.drawMutedParagraph("No technical parameters extracted for this pump.");
            } else {
                List<TableColumn> paramCols = List.of(
                        new TableColumn("Parameter (Group)", 84f),
                        new TableColumn("State", 62f),
                        new TableColumn("Effective Value", 94f),
                        new TableColumn("Historical / Superseded", 96f),
                        new TableColumn("Conflicting Values", 88f),
                        new TableColumn("Source Reference", 99.28f)
                );
                List<List<String>> rows = new ArrayList<>();
                for (ReportPumpParameter param : params) {
                    String paramName = param.displayLabel() + "\n(" + param.parameterGroup() + " / " + param.parameterName() + ")";
                    String stateStr = param.withdrawn()
                            ? "WITHDRAWN\n(" + param.resolutionState() + ")"
                            : param.resolutionState() + "\n[" + param.extractionStatus() + "]";
                    String effectiveStr = param.withdrawn()
                            ? "Excluded (WITHDRAWN)"
                            : formatSingleValue(param.effectiveValue(), "Not active");
                    String histStr = formatValueList(param.historicalValues());
                    String confStr = formatValueList(param.conflictingValues());
                    String srcStr = formatSourceSummary(param.primarySource());
                    rows.add(List.of(paramName, stateStr, effectiveStr, histStr, confStr, srcStr));
                }
                pdf.drawTable(paramCols, rows);
            }

            if (p.specialRequirements() != null && !p.specialRequirements().isEmpty()) {
                pdf.drawBoldParagraph("Special Requirements:");
                for (String sr : p.specialRequirements()) {
                    pdf.drawIndentedParagraph(10f, false, PdfLayoutWriter.TEXT_DARK, "- " + sr);
                }
            }
        }
    }

    private void renderBidConditionsSections(PdfLayoutWriter pdf, TenderReport report) throws IOException {
        Map<BidConditionCategory, List<ReportBidCondition>> byCat = report.bidConditions().conditionsByCategory();
        List<ReportBidCondition> eligibilityConditions = new ArrayList<>();
        List<ReportBidCondition> financialAndSubmission = new ArrayList<>();

        if (byCat != null) {
            byCat.forEach((cat, list) -> {
                if (FINANCIAL_AND_SUBMISSION_CATEGORIES.contains(cat)) {
                    financialAndSubmission.addAll(safeList(list));
                } else {
                    eligibilityConditions.addAll(safeList(list));
                }
            });
        }

        pdf.drawSectionHeading("5A. Bid Eligibility, Qualification & Commercial Conditions");
        if (eligibilityConditions.isEmpty()) {
            pdf.drawMutedParagraph("No general bid eligibility, qualification, or commercial conditions extracted.");
        } else {
            for (ReportBidCondition root : eligibilityConditions) {
                renderBidConditionTree(pdf, root, 0);
            }
        }

        pdf.drawSectionHeading("5B. Financial & Submission Requirements");
        if (financialAndSubmission.isEmpty()) {
            pdf.drawMutedParagraph("No financial deposit, fee, or submission deadline conditions extracted.");
        } else {
            for (ReportBidCondition root : financialAndSubmission) {
                renderBidConditionTree(pdf, root, 0);
            }
        }

        List<ReportDocumentRequirement> docReqs = safeList(report.bidConditions().documentRequirements());
        pdf.drawSubHeading("Required Submission Document Checklist (" + docReqs.size() + ")");
        if (docReqs.isEmpty()) {
            pdf.drawMutedParagraph("No required bidder submission documents extracted.");
        } else {
            List<TableColumn> cols = List.of(
                    new TableColumn("Code & Document", 118f),
                    new TableColumn("Level / Applicability", 86f),
                    new TableColumn("Purpose / Stage / Clause", 114f),
                    new TableColumn("Original Wording", 104f),
                    new TableColumn("Source Reference", 101.28f)
            );
            List<List<String>> rows = new ArrayList<>();
            for (ReportDocumentRequirement r : docReqs) {
                String details = nonBlankOr(r.purpose(), "-")
                        + (r.submissionStage() != null ? "\nStage: " + r.submissionStage() : "")
                        + (r.clauseNumber() != null ? "\nClause: " + r.clauseNumber() : "")
                        + (r.relatedCriterion() != null ? "\nCriterion: " + r.relatedCriterion() : "");
                rows.add(List.of(
                        r.requirementCode() + ": " + r.documentName(),
                        r.requirementLevel() + " / " + r.applicableBidderCategory() + "\n[" + r.extractionStatus() + "]",
                        details,
                        nonBlankOr(r.originalWording(), "Not quoted"),
                        formatSourceSummary(r.sourceReference())
                ));
            }
            pdf.drawTable(cols, rows);
        }
    }

    private void renderBidConditionTree(PdfLayoutWriter pdf, ReportBidCondition c, int depth) throws IOException {
        float indent = Math.min(48f, depth * 14f);
        String operatorBadge = c.logicalOperator() != null
                && c.logicalOperator() != com.analyzertensor.tis.common.enums.LogicalOperator.NONE
                ? "[" + c.logicalOperator().name() + " GROUP] "
                : "";
        String withdrawnBadge = c.withdrawn() ? " [WITHDRAWN - EXCLUDED FROM ACTIVE]" : "";
        String heading = (depth > 0 ? "+-- " : "")
                + operatorBadge + c.conditionCode() + " (" + c.category() + "): "
                + nonBlankOr(c.title(), nonBlankOr(c.subType(), "Condition"))
                + withdrawnBadge;

        java.awt.Color titleColor = c.withdrawn() ? PdfLayoutWriter.RED_TEXT : PdfLayoutWriter.NAVY;
        pdf.drawIndentedParagraph(indent, true, titleColor, heading);

        StringJoiner meta = new StringJoiner(" | ");
        meta.add("Level: " + c.requirementLevel());
        meta.add("Applicability: " + c.applicability());
        if (c.clauseNumber() != null && !c.clauseNumber().isBlank()) {
            meta.add("Clause: " + c.clauseNumber());
        }
        if (c.thresholdWording() != null && !c.thresholdWording().isBlank()) {
            meta.add("Threshold: " + c.thresholdWording());
        }
        if (c.amountNumeric() != null) {
            String curr = c.currencyCode() != null ? c.currencyCode() + " " : "(currency unspecified) ";
            meta.add("Amount: " + curr + c.amountNumeric().toPlainString()
                    + (c.normalizedAmount() != null ? " (norm: " + c.normalizedAmount().toPlainString() + ")" : ""));
        }
        if (c.percentageValue() != null) {
            meta.add("Percentage: " + c.percentageValue().toPlainString() + "%");
        }
        if (c.durationValue() != null) {
            meta.add("Duration: " + c.durationValue() + (c.durationUnit() != null ? " " + c.durationUnit() : ""));
        }
        if (c.requiredCount() != null) {
            meta.add("Count: " + c.requiredCount());
        }
        if (c.financialYearRange() != null) {
            meta.add("FY Range: " + c.financialYearRange());
        }
        if (c.eventTimestampText() != null) {
            meta.add("Event Date: " + c.eventTimestampText());
        }
        if (c.exceptionsExemptions() != null && !c.exceptionsExemptions().isBlank()) {
            meta.add("Exemptions: " + c.exceptionsExemptions());
        }
        pdf.drawIndentedParagraph(indent + 8f, false, PdfLayoutWriter.TEXT_DARK, meta.toString());

        if (c.structuredSummary() != null && !c.structuredSummary().isBlank()) {
            pdf.drawIndentedParagraph(indent + 8f, false, PdfLayoutWriter.TEXT_DARK, "Summary: " + c.structuredSummary());
        }
        if (c.originalText() != null && !c.originalText().isBlank()) {
            pdf.drawIndentedParagraph(indent + 8f, false, PdfLayoutWriter.TEXT_MUTED, "Original Clause Text: " + c.originalText());
        }
        if (c.withdrawn()) {
            pdf.drawIndentedParagraph(indent + 8f, true, PdfLayoutWriter.RED_TEXT,
                    "Effective Value: None (condition WITHDRAWN)");
        } else if (c.effectiveValue() != null) {
            pdf.drawIndentedParagraph(indent + 8f, false, PdfLayoutWriter.GREEN_TEXT,
                    "Effective Value: " + formatSingleValue(c.effectiveValue(), ""));
        }
        if (!safeList(c.historicalValues()).isEmpty()) {
            pdf.drawIndentedParagraph(indent + 8f, false, PdfLayoutWriter.TEXT_MUTED,
                    "Historical / Superseded Values:\n" + formatValueList(c.historicalValues()));
        }
        if (!safeList(c.conflictingValues()).isEmpty()) {
            pdf.drawIndentedParagraph(indent + 8f, true, PdfLayoutWriter.AMBER_TEXT,
                    "CONFLICTING VALUES:\n" + formatValueList(c.conflictingValues()));
        }
        pdf.drawIndentedParagraph(indent + 8f, false, PdfLayoutWriter.SLATE,
                "Source: " + formatSourceSummary(c.sourceReference()));

        if (c.childConditions() != null) {
            for (ReportBidCondition child : c.childConditions()) {
                renderBidConditionTree(pdf, child, depth + 1);
            }
        }
    }

    private void renderCorrigendumHistory(PdfLayoutWriter pdf, TenderReport report) throws IOException {
        pdf.drawSectionHeading("6. Corrigendum, Amendment & Precedence Resolution History");
        List<ReportCorrigendum> corrigenda = safeList(report.corrigendumHistory().corrigenda());
        List<ReportAmendment> amendments = safeList(report.corrigendumHistory().amendments());
        List<ReportResolutionDecision> decisions = safeList(report.corrigendumHistory().resolutionDecisions());

        if (corrigenda.isEmpty() && amendments.isEmpty() && decisions.isEmpty()) {
            pdf.drawMutedParagraph("No corrigenda, addenda, or precedence resolution decisions recorded.");
            return;
        }

        if (!corrigenda.isEmpty()) {
            pdf.drawSubHeading("Identified Corrigenda / Clarifications (" + corrigenda.size() + ")");
            List<TableColumn> cols = List.of(
                    new TableColumn("Seq", 28f),
                    new TableColumn("Type & Number", 110f),
                    new TableColumn("Issue Date", 72f),
                    new TableColumn("Document & Title", 170f),
                    new TableColumn("Evidence & Source", 143.28f)
            );
            List<List<String>> rows = corrigenda.stream()
                    .map(c -> List.of(
                            String.valueOf(c.sequenceOrder()),
                            c.corrigendumType() + " " + nonBlankOr(c.corrigendumNumber(), ""),
                            c.issueDate() != null ? c.issueDate().toString() : "Unstated",
                            c.originalFilename() + (c.title() != null ? "\n" + c.title() : ""),
                            "Conf: " + c.classificationConfidence()
                                    + (c.sourceReference() != null ? "\n" + formatCoordinates(c.sourceReference()) : "")
                    ))
                    .toList();
            pdf.drawTable(cols, rows);
        }

        if (!amendments.isEmpty()) {
            pdf.drawSubHeading("Parsed Amendment Items (" + amendments.size() + ")");
            List<TableColumn> cols = List.of(
                    new TableColumn("Action", 62f),
                    new TableColumn("Association Status", 86f),
                    new TableColumn("Target", 104f),
                    new TableColumn("Revised Value / Notes", 136f),
                    new TableColumn("Original Excerpt & Source", 135.28f)
            );
            List<List<String>> rows = amendments.stream()
                    .map(a -> List.of(
                            String.valueOf(a.amendmentAction()),
                            a.associationStatus() + "\n(Conf: " + a.associationConfidence() + ")",
                            nonBlankOr(a.targetPumpTag(), nonBlankOr(a.targetPumpName(), "-"))
                                    + (a.targetParameterName() != null ? " / " + a.targetParameterName() : "")
                                    + (a.targetClauseReference() != null ? "\nClause: " + a.targetClauseReference() : ""),
                            nonBlankOr(a.revisedRawValue(), nonBlankOr(a.clarificationNotes(), "No replacement value")),
                            nonBlankOr(a.originalTextExcerpt(), "-")
                                    + (a.sourceReference() != null ? "\n" + formatCoordinates(a.sourceReference()) : "")
                    ))
                    .toList();
            pdf.drawTable(cols, rows);
        }

        if (!decisions.isEmpty()) {
            pdf.drawSubHeading("Precedence Resolution Decisions (" + decisions.size() + ")");
            List<TableColumn> cols = List.of(
                    new TableColumn("Logical Requirement", 125f),
                    new TableColumn("Status & Rule", 92f),
                    new TableColumn("Precedence Comparison", 132f),
                    new TableColumn("Explanation & Ambiguity Notes", 174.28f)
            );
            List<List<String>> rows = decisions.stream()
                    .map(d -> List.of(
                            nonBlankOr(d.logicalRequirementLabel(), d.targetType() + " " + d.targetId()),
                            d.resolutionStatus() + "\n" + d.ruleApplied(),
                            nonBlankOr(d.precedenceComparison(), "-")
                                    + (d.amendmentRelationship() != null ? "\nRel: " + d.amendmentRelationship() : ""),
                            nonBlankOr(d.explanation(), "-")
                                    + (d.ambiguityNotes() != null && !d.ambiguityNotes().isBlank() ? "\nAmbiguity: " + d.ambiguityNotes() : "")
                    ))
                    .toList();
            pdf.drawTable(cols, rows);
        }
    }

    private void renderConflictsSection(PdfLayoutWriter pdf, TenderReport report) throws IOException {
        pdf.drawSectionHeading("7. Conflicts & Unresolved Ambiguities");
        List<ReportResolutionDecision> unresolved = safeList(report.corrigendumHistory().unresolvedConflicts());
        List<List<String>> conflictRows = collectFieldConflictRows(report);

        if (unresolved.isEmpty() && conflictRows.isEmpty()) {
            pdf.drawMutedParagraph("No unresolved conflicts or equal-precedence ambiguities detected.");
            return;
        }

        if (!unresolved.isEmpty()) {
            pdf.drawCalloutBox(
                    "UNRESOLVED RESOLUTION CONFLICTS: " + unresolved.size(),
                    "The following items could not be automatically resolved due to equal-precedence contradiction, ambiguity, or missing amendment evidence.",
                    PdfLayoutWriter.RED_BG,
                    PdfLayoutWriter.RED_TEXT
            );
            List<TableColumn> cols = List.of(
                    new TableColumn("Target Label", 130f),
                    new TableColumn("Status / Rule", 96f),
                    new TableColumn("Precedence Comparison", 130f),
                    new TableColumn("Explanation / Ambiguity Notes", 167.28f)
            );
            List<List<String>> rows = unresolved.stream()
                    .map(d -> List.of(
                            nonBlankOr(d.logicalRequirementLabel(), d.targetType() + " " + d.targetId()),
                            d.resolutionStatus() + "\n" + d.ruleApplied(),
                            nonBlankOr(d.precedenceComparison(), "-"),
                            nonBlankOr(d.ambiguityNotes(), nonBlankOr(d.explanation(), "-"))
                    ))
                    .toList();
            pdf.drawTable(cols, rows);
        }

        if (!conflictRows.isEmpty()) {
            pdf.drawSubHeading("Conflicting Candidate Values Across Requirements (" + conflictRows.size() + ")");
            List<TableColumn> cols = List.of(
                    new TableColumn("Requirement / Field", 145f),
                    new TableColumn("Conflicting Candidates & Source References", 378.28f)
            );
            pdf.drawTable(cols, conflictRows);
        }
    }

    private void renderValidationWarnings(PdfLayoutWriter pdf, List<ReportWarning> rawWarnings) throws IOException {
        List<ReportWarning> warnings = safeList(rawWarnings);
        pdf.drawSectionHeading("8. Validation Warnings");
        if (warnings.isEmpty()) {
            pdf.drawMutedParagraph("No validation warnings generated for this tender.");
            return;
        }
        List<TableColumn> cols = List.of(
                new TableColumn("Severity / Type", 104f),
                new TableColumn("Target & Status", 96f),
                new TableColumn("Warning Message", 174f),
                new TableColumn("Source References", 149.28f)
        );
        List<List<String>> rows = new ArrayList<>();
        for (ReportWarning w : warnings) {
            String srcText = "Primary: " + formatSourceSummary(w.primarySource())
                    + (w.secondarySource() != null ? "\nSecondary: " + formatSourceSummary(w.secondarySource()) : "");
            rows.add(List.of(
                    w.severity() + "\n" + w.warningType(),
                    nonBlankOr(w.targetType() != null ? w.targetType().name() : null, "TENDER")
                            + "\nStatus: " + nonBlankOr(w.resolutionStatus(), "OPEN"),
                    nonBlankOr(w.message(), "-"),
                    srcText
            ));
        }
        pdf.drawTable(cols, rows);
    }

    private void renderTraceabilitySummary(PdfLayoutWriter pdf, TenderReport report) throws IOException {
        pdf.drawSectionHeading("9. Source Traceability Notes");
        pdf.drawParagraph("All active values, historical/superseded candidates, conflicting values, bid conditions, "
                + "required submission documents, and validation warnings in this report retain direct source coordinates "
                + "(source document filename, source type, page number, Excel sheet/cell coordinate, section heading, and raw excerpt) "
                + "where present in the persisted source ledger. Unspecified source attributes are omitted rather than fabricated, "
                + "and internal storage paths/keys are never included in exports.");
    }

    private List<List<String>> collectFieldConflictRows(TenderReport report) {
        List<List<String>> rows = new ArrayList<>();
        for (ReportPump p : safeList(report.pumpRequirements())) {
            if (p.quantity() != null && !safeList(p.quantity().conflictingValues()).isEmpty()) {
                rows.add(List.of(
                        p.pumpCode() + " (" + p.pumpName() + ") - Quantity",
                        formatValueList(p.quantity().conflictingValues())
                ));
            }
            for (ReportPumpParameter param : safeList(p.parameters())) {
                if (!safeList(param.conflictingValues()).isEmpty()) {
                    rows.add(List.of(
                            p.pumpCode() + " (" + p.pumpName() + ") - " + param.displayLabel(),
                            formatValueList(param.conflictingValues())
                    ));
                }
            }
        }
        if (report.bidConditions().conditionsByCategory() != null) {
            report.bidConditions().conditionsByCategory().values()
                    .forEach(list -> collectConditionConflicts(list, rows));
        }
        return rows;
    }

    private void collectConditionConflicts(List<ReportBidCondition> list, List<List<String>> rows) {
        for (ReportBidCondition c : safeList(list)) {
            if (!safeList(c.conflictingValues()).isEmpty()) {
                rows.add(List.of(
                        c.conditionCode() + " (" + c.category() + ")",
                        formatValueList(c.conflictingValues())
                ));
            }
            if (c.childConditions() != null && !c.childConditions().isEmpty()) {
                collectConditionConflicts(c.childConditions(), rows);
            }
        }
    }

    private static String formatSingleValue(ReportValue v, String emptyText) {
        if (v == null) {
            return emptyText;
        }
        StringJoiner sj = new StringJoiner(" | ");
        sj.add(nonBlankOr(v.rawValue(), nonBlankOr(v.normalizedValue(), "N/A")));
        if (v.normalizedValue() != null && !v.normalizedValue().equals(v.rawValue())) {
            sj.add("Norm: " + v.normalizedValue());
        }
        sj.add("State: " + v.resolutionState());
        if (v.precedenceRank() != null) {
            sj.add("Rank " + v.precedenceRank());
        }
        if (v.documentName() != null) {
            sj.add("Doc: " + v.documentName());
        }
        if (v.sourceReference() != null) {
            sj.add(formatCoordinates(v.sourceReference()));
        }
        return sj.toString();
    }

    private static String formatValueList(List<ReportValue> values) {
        if (values == null || values.isEmpty()) {
            return "None";
        }
        StringJoiner sj = new StringJoiner("\n");
        for (ReportValue v : values) {
            sj.add("- " + formatSingleValue(v, ""));
        }
        return sj.toString();
    }

    private static String formatSourceSummary(ReportSourceSummary summary) {
        if (summary == null) {
            return "Source metadata unavailable";
        }
        StringJoiner sj = new StringJoiner(" | ");
        if (summary.documentName() != null && !summary.documentName().isBlank()) {
            sj.add(summary.documentName());
        }
        if (summary.sourceReference() != null) {
            String coords = formatCoordinates(summary.sourceReference());
            if (!coords.isBlank()) {
                sj.add(coords);
            }
        }
        return sj.length() > 0 ? sj.toString() : "Source metadata unavailable";
    }

    private static String formatCoordinates(ReportSourceCoordinates c) {
        if (c == null) {
            return "";
        }
        StringJoiner sj = new StringJoiner(", ");
        if (c.sourceType() != null) {
            sj.add(c.sourceType().name());
        }
        if (c.pageNumber() != null) {
            sj.add("Page " + c.pageNumber());
        }
        if (c.sheetName() != null && !c.sheetName().isBlank()) {
            sj.add("Sheet: " + c.sheetName());
        }
        if (c.cellCoordinate() != null && !c.cellCoordinate().isBlank()) {
            sj.add("Cell: " + c.cellCoordinate());
        } else if (c.rowIndex() != null) {
            sj.add("Row " + c.rowIndex());
        }
        if (c.sectionName() != null && !c.sectionName().isBlank()) {
            sj.add("Sec: " + c.sectionName());
        }
        if (c.rawExcerpt() != null && !c.rawExcerpt().isBlank()) {
            sj.add("Excerpt: \"" + c.rawExcerpt() + "\"");
        }
        return sj.toString();
    }

    private static <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static String valOrDash(Integer val) {
        return val != null ? String.valueOf(val) : "-";
    }

    private static String nonBlankOr(String val, String fallback) {
        return val != null && !val.isBlank() ? val : fallback;
    }
}

package com.analyzertensor.tis.extraction.bid;

import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.BidderApplicability;
import com.analyzertensor.tis.common.enums.RequirementLevel;
import com.analyzertensor.tis.extraction.bid.BidConditionClassificationService.ClassificationResult;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.ClauseContext;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.DocumentRequirementCandidate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Extracts structured submission document requirements (certificates, statutory registrations,
 * financials, authorizations, declarations, EMD proof) preserving mandatory vs. conditional/optional status.
 */
@Service
public class DocumentRequirementExtractionService {

    private static final List<DocumentTemplate> DOCUMENT_TEMPLATES = List.of(
            new DocumentTemplate("GST Registration Certificate", List.of("gst registration", "gstin", "gst certificate"),
                    "Tax compliance verification", "GST Authority", "Tax Eligibility"),
            new DocumentTemplate("PAN Card", List.of("pan card", "permanent account number", "copy of pan"),
                    "Taxpayer identity verification", "Income Tax Department", "Bidder Identity"),
            new DocumentTemplate("Company Registration / Incorporation Certificate", List.of("certificate of incorporation", "company registration", "partnership deed", "firm registration"),
                    "Legal entity verification", "Registrar of Companies / Registrar", "Legal Status"),
            new DocumentTemplate("EPF Registration", List.of("epf", "provident fund"),
                    "Statutory labor welfare compliance", "EPFO", "Statutory Compliance"),
            new DocumentTemplate("ESIC Registration", List.of("esic", "employee state insurance"),
                    "Statutory employee insurance compliance", "ESIC", "Statutory Compliance"),
            new DocumentTemplate("Contractor License", List.of("contractor license", "class-a license", "electrical license", "valid license"),
                    "Contractor qualification compliance", "Licensing Authority", "Registration"),
            new DocumentTemplate("Work Orders", List.of("work order", "purchase order", "award letter"),
                    "Proof of past project award", "Client Organization", "Past Experience"),
            new DocumentTemplate("Completion Certificates", List.of("completion certificate", "experience certificate", "performance certificate"),
                    "Proof of satisfactory execution", "Client / Issuing Authority", "Technical Experience"),
            new DocumentTemplate("Audited Balance Sheets", List.of("audited balance sheet", "audited financial statement", "profit and loss"),
                    "Financial capacity verification", "Statutory Auditor", "Financial Qualification"),
            new DocumentTemplate("Turnover Certificate / CA Certificate", List.of("turnover certificate", "ca certificate", "chartered accountant certificate"),
                    "Annual turnover verification", "Chartered Accountant", "Financial Qualification"),
            new DocumentTemplate("Bank Solvency Certificate", List.of("solvency certificate", "bank solvency", "credit facility certificate"),
                    "Financial solvency verification", "Scheduled / Nationalized Bank", "Financial Solvency"),
            new DocumentTemplate("Affidavit / Self-Declaration", List.of("affidavit", "non-blacklisting declaration", "self-declaration", "undertaking"),
                    "Non-blacklisting / truthfulness declaration", "Notary / Authorized Signatory", "Eligibility Declaration"),
            new DocumentTemplate("Power of Attorney / Board Resolution", List.of("power of attorney", "board resolution"),
                    "Authorized signatory validation", "Board / Notary", "Authorization"),
            new DocumentTemplate("OEM Authorization (MAF)", List.of("oem authorization", "manufacturer authorization", "maf", "authorization letter"),
                    "OEM support & warranty backing", "Original Equipment Manufacturer", "Authorized Dealer Eligibility"),
            new DocumentTemplate("Technical Compliance Statement", List.of("technical compliance", "datasheet compliance", "deviation statement"),
                    "Technical specification compliance", "Bidder", "Technical Bid"),
            new DocumentTemplate("EMD Payment Proof", List.of("emd payment proof", "emd receipt", "emd proof", "copy of dd", "bg copy", "bid security proof", "bid security receipt", "proof of emd"),
                    "Verification of Bid Security deposit", "Issuing Bank / Portal", "Fee & EMD")
    );

    private static final Pattern ISSUING_AUTHORITY = Pattern.compile(
            "(?:issued\\s+by|certified\\s+by|attested\\s+by|from)\\s+([A-Za-z][A-Za-z0-9\\s,&/\\-]{3,80}?)(?:[.,;]|$)",
            Pattern.CASE_INSENSITIVE
    );

    public List<DocumentRequirementCandidate> extractDocuments(
            String clauseText,
            ClassificationResult classification,
            ClauseContext context) {
        String trimmed = clauseText.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        RequirementLevel level = classification.requirementLevel();
        BidderApplicability applicability = classification.applicability();
        String stage = detectSubmissionStage(lower, context.sectionHeading());
        String customAuthority = extractIssuingAuthority(trimmed);

        Map<String, DocumentRequirementCandidate> matched = new LinkedHashMap<>();
        for (DocumentTemplate template : DOCUMENT_TEMPLATES) {
            for (String keyword : template.keywords()) {
                if (lower.contains(keyword)) {
                    String authority = customAuthority != null ? customAuthority : template.defaultAuthority();
                    BidderApplicability docApp = template.name().contains("OEM Authorization")
                            && applicability == BidderApplicability.ALL_BIDDERS
                            ? BidderApplicability.AUTHORIZED_DEALER
                            : applicability;
                    RequirementLevel docLevel = refineDocumentLevel(lower, template, level);
                    matched.putIfAbsent(template.name(), new DocumentRequirementCandidate(
                            template.name(),
                            template.purpose(),
                            docLevel,
                            docApp,
                            template.relatedCriterion(),
                            authority,
                            stage,
                            classification.clauseNumber(),
                            trimmed,
                            BidConditionStatus.EXTRACTED,
                            classification.confidence(),
                            docLevel == RequirementLevel.OPTIONAL ? "Explicitly optional / non-mandatory document" : null,
                            context.sourceReference()
                    ));
                    break;
                }
            }
        }

        // Handle tender-specific custom document mentions when explicit submission verb is present
        if (matched.isEmpty() && lower.contains("document")) {
            matched.put(trimmed.length() > 100 ? trimmed.substring(0, 100) : trimmed,
                    new DocumentRequirementCandidate(
                            deriveCustomDocumentName(trimmed),
                            "Tender-specific submission requirement",
                            level,
                            applicability,
                            "Bid Submission",
                            customAuthority,
                            stage,
                            classification.clauseNumber(),
                            trimmed,
                            BidConditionStatus.EXTRACTED,
                            new BigDecimal("0.7800"),
                            "Tender-specific document requirement extracted from wording",
                            context.sourceReference()
                    ));
        }

        return List.copyOf(matched.values());
    }

    private RequirementLevel refineDocumentLevel(String lower, DocumentTemplate template, RequirementLevel clauseLevel) {
        if (clauseLevel == RequirementLevel.OPTIONAL || clauseLevel == RequirementLevel.INFORMATIONAL) {
            return clauseLevel;
        }
        if (lower.contains("if applicable") || template.name().contains("OEM Authorization")
                || template.name().contains("ESIC") || template.name().contains("EPF")) {
            if (lower.contains("if applicable") || lower.contains("in case of") || lower.contains("where applicable")) {
                return RequirementLevel.CONDITIONAL;
            }
        }
        if (clauseLevel == RequirementLevel.NOT_STATED && (lower.contains("submit") || lower.contains("enclose") || lower.contains("upload"))) {
            return RequirementLevel.MANDATORY;
        }
        return clauseLevel;
    }

    private String detectSubmissionStage(String lower, String heading) {
        String combined = lower + " " + (heading == null ? "" : heading.toLowerCase(Locale.ROOT));
        if (combined.contains("cover-i") || combined.contains("envelope 1") || combined.contains("technical bid") || combined.contains("pre-qualification")) {
            return "Technical Bid (Cover-I)";
        }
        if (combined.contains("cover-ii") || combined.contains("envelope 2") || combined.contains("financial bid") || combined.contains("price bid")) {
            return "Financial Bid (Cover-II)";
        }
        if (combined.contains("award") || combined.contains("before signing")) {
            return "Post-Award / Agreement Stage";
        }
        return null;
    }

    private String extractIssuingAuthority(String text) {
        Matcher m = ISSUING_AUTHORITY.matcher(text);
        return m.find() ? m.group(1).trim() : null;
    }

    private String deriveCustomDocumentName(String text) {
        String clean = text.replaceAll("\\s+", " ").trim();
        return clean.length() <= 120 ? clean : clean.substring(0, 117) + "...";
    }

    private record DocumentTemplate(
            String name,
            List<String> keywords,
            String purpose,
            String defaultAuthority,
            String relatedCriterion) {
    }
}

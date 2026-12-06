package com.analyzertensor.tis.extraction.bid;

import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidderApplicability;
import com.analyzertensor.tis.common.enums.RequirementLevel;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.ClauseContext;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Context-aware classifier assigning {@link BidConditionCategory}, {@link RequirementLevel},
 * {@link BidderApplicability}, and false-positive guards using sentence context,
 * active section headings, and clause structure.
 */
@Service
public class BidConditionClassificationService {

    private static final Pattern CLAUSE_NO_PATTERN = Pattern.compile(
            "^\\s*(?:clause|cl\\.?|section|sec\\.?|item)?\\s*(\\d+(?:\\.\\d+){0,4}|\\([a-z]\\))\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern PROJECT_ESTIMATED_COST_ONLY = Pattern.compile(
            "\\b(?:estimated\\s+(?:cost|value)\\s+of\\s+(?:the\\s+)?(?:work|project|tender)|"
                    + "tender\\s+estimated\\s+value|put\\s+to\\s+tender\\s+cost)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern PUMP_TECH_NOISE = Pattern.compile(
            "\\b(?:flow\\s+rate|total\\s+dynamic\\s+head|tdh|npshr?|impeller\\s+(?:diameter|material)|"
                    + "casing\\s+material|rated\\s+speed|rpm|suction\\s+lift|seal\\s+type)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern CONTRACT_EXECUTION_PERIOD_ONLY = Pattern.compile(
            "\\b(?:contract\\s+(?:completion|execution)\\s+period|period\\s+of\\s+completion\\s+of\\s+(?:work|project)|"
                    + "time\\s+allowed\\s+for\\s+completion|delivery\\s+schedule\\s+of\\s+pumps)\\b",
            Pattern.CASE_INSENSITIVE
    );

    public ClassificationResult classify(String clauseText, ClauseContext context) {
        if (clauseText == null || clauseText.isBlank()) {
            return ClassificationResult.rejected("Empty clause");
        }
        String trimmed = clauseText.trim();
        if (trimmed.length() < 10) {
            return ClassificationResult.rejected("Too short");
        }

        String lower = trimmed.toLowerCase(Locale.ROOT);
        String headingLower = context.sectionHeading() == null
                ? ""
                : context.sectionHeading().toLowerCase(Locale.ROOT);
        String combined = (headingLower + " " + lower).trim();

        // Guard against false positives (project estimate without turnover criterion, technical pump duties, contract execution duration)
        if (PROJECT_ESTIMATED_COST_ONLY.matcher(lower).find()
                && !containsAny(lower, "turnover", "net worth", "solvency", "similar work", "costing not less than", "% of estimated")) {
            return ClassificationResult.rejected("Project estimated cost statement rather than bidder qualification");
        }
        if (PUMP_TECH_NOISE.matcher(lower).find()
                && !containsAny(lower, "bidder", "eligibility", "emd", "turnover", "experience", "certificate", "submission", "deadline", "document")) {
            return ClassificationResult.rejected("Technical equipment specification parameter rather than bid condition");
        }
        if (CONTRACT_EXECUTION_PERIOD_ONLY.matcher(lower).find()
                && !containsAny(lower, "bid validity", "submission", "experience", "similar work", "preceding", "last ")) {
            return ClassificationResult.rejected("Project delivery/execution duration rather than bid submission/qualification");
        }

        String clauseNo = extractClauseNumber(trimmed);
        if (clauseNo == null) {
            clauseNo = context.clauseNumber();
        }
        RequirementLevel level = detectRequirementLevel(lower);
        BidderApplicability applicability = detectApplicability(lower, headingLower);

        // Priority order for specific commercial & submission signals first:
        if (isEmdClause(lower, headingLower)) {
            return accepted(BidConditionCategory.EMD, level, applicability, clauseNo, "0.9400", "Matched EMD / Bid Security cues");
        }
        if (isTenderFeeClause(lower, headingLower)) {
            return accepted(BidConditionCategory.TENDER_FEE, level, applicability, clauseNo, "0.9300", "Matched tender/processing fee cues");
        }
        if (isBidValidityClause(lower, headingLower)) {
            return accepted(BidConditionCategory.BID_VALIDITY, level, applicability, clauseNo, "0.9300", "Matched bid validity cues");
        }
        if (isPreBidClause(lower, headingLower)) {
            return accepted(BidConditionCategory.PRE_BID, level, applicability, clauseNo, "0.9200", "Matched pre-bid meeting cues");
        }
        if (isClarificationClause(lower, headingLower)) {
            return accepted(BidConditionCategory.CLARIFICATION, level, applicability, clauseNo, "0.9000", "Matched clarification deadline/query cues");
        }
        if (isSubmissionScheduleClause(lower, headingLower)) {
            return accepted(BidConditionCategory.SUBMISSION_DEADLINE, level, applicability, clauseNo, "0.9300", "Matched bid submission / opening schedule cues");
        }
        if (isConsortiumClause(lower, headingLower)) {
            return accepted(BidConditionCategory.CONSORTIUM, level, applicability, clauseNo, "0.9000", "Matched consortium / JV eligibility cues");
        }
        if (isFinancialClause(lower, headingLower)) {
            return accepted(BidConditionCategory.FINANCIAL_QUALIFICATION, level, applicability, clauseNo, "0.9200", "Matched financial qualification cues");
        }
        if (isExperienceOrSimilarWorkClause(lower, headingLower)) {
            BidConditionCategory cat = containsAny(combined, "certification", "iso ", "isi ", "manufacturing facility", "technical capacity", "equipment", "testing facility")
                    && !containsAny(lower, "similar work", "completed", "project")
                    ? BidConditionCategory.TECHNICAL_QUALIFICATION
                    : BidConditionCategory.EXPERIENCE;
            return accepted(cat, level, applicability, clauseNo, "0.9000", "Matched experience / similar-work cues");
        }
        if (isTechnicalQualificationClause(lower, headingLower)) {
            return accepted(BidConditionCategory.TECHNICAL_QUALIFICATION, level, applicability, clauseNo, "0.8900", "Matched technical qualification cues");
        }
        if (isRegistrationClause(lower, headingLower)) {
            return accepted(BidConditionCategory.REGISTRATION, level, applicability, clauseNo, "0.8800", "Matched registration / statutory license cues");
        }
        if (isDocumentRequirementClause(lower, headingLower) && !isBidderRoleEligibilityStatement(lower)) {
            return accepted(BidConditionCategory.DOCUMENT_REQUIREMENT, level, applicability, clauseNo, "0.8700", "Matched submission document requirement cues");
        }
        if (isGeneralEligibilityClause(lower, headingLower)) {
            return accepted(BidConditionCategory.ELIGIBILITY, level, applicability, clauseNo, "0.8500", "Matched bidder eligibility cues");
        }
        if (isGeneralBidCondition(lower, headingLower)) {
            return accepted(BidConditionCategory.GENERAL_BID_CONDITION, level, applicability, clauseNo, "0.7800", "Matched general bid condition cues");
        }

        return ClassificationResult.rejected("Unrelated tender prose");
    }

    public RequirementLevel detectRequirementLevel(String lower) {
        if (containsAny(lower, "for information only", "indicative only", "for reference only",
                "for general information", "note:", "informational")) {
            return RequirementLevel.INFORMATIONAL;
        }
        if (containsAny(lower, "optional", "may optionally", "at bidder's option", "at the option of",
                "desirable", "preferable", "where available", "if available")) {
            return RequirementLevel.OPTIONAL;
        }
        if (containsAny(lower, "if applicable", "where applicable", "in case of", "subject to",
                "unless exempted", "exempted if", "in case the bidder is", "for consortium", "for authorized dealer",
                "where joint venture", "where oem", "if participating", "if the bidder", "only if")) {
            return RequirementLevel.CONDITIONAL;
        }
        if (containsAny(lower, "shall", "must", "mandatory", "mandatorily", "compulsory", "essential",
                "minimum", "at least", "not less than", "liable to be rejected", "disqualified",
                "required to submit", "required to enclose", "have to submit")) {
            return RequirementLevel.MANDATORY;
        }
        if (lower.contains("may ")) {
            return RequirementLevel.OPTIONAL;
        }
        return RequirementLevel.NOT_STATED;
    }

    public BidderApplicability detectApplicability(String lower, String headingLower) {
        String combined = lower + " " + headingLower;
        if (containsAny(combined, "lead member", "lead partner")) {
            return BidderApplicability.CONSORTIUM_LEAD;
        }
        if (containsAny(combined, "other partner", "each partner", "other member", "jv partner", "consortium partner")) {
            return BidderApplicability.CONSORTIUM_PARTNER;
        }
        if (containsAny(combined, "consortium", "joint venture", "jv ")) {
            return BidderApplicability.CONSORTIUM;
        }
        if (containsAny(combined, "mse", "msme", "nsic", "startup", "start-up")) {
            return BidderApplicability.MSE_STARTUP;
        }
        if (containsAny(combined, "authorized dealer", "authorised dealer", "authorized agent", "authorised agent", "distributor", "oem authorization", "maf")) {
            return BidderApplicability.AUTHORIZED_DEALER;
        }
        if (containsAny(combined, "original equipment manufacturer", "oem", "registered manufacturer", "pump manufacturer")) {
            return BidderApplicability.MANUFACTURER;
        }
        if (containsAny(combined, "registered contractor", "class-a contractor", "class a contractor", "epc contractor", "civil contractor")) {
            return BidderApplicability.CONTRACTOR;
        }
        return BidderApplicability.ALL_BIDDERS;
    }

    private boolean isEmdClause(String lower, String heading) {
        if (isDocumentChecklistListOnly(lower)
                && !containsAny(lower, "emd of ", "earnest money of ", "amount of emd", "emd amount")) {
            return false;
        }
        return containsAny(lower, "earnest money", "emd", "bid security", "bid bond")
                || (containsAny(heading, "earnest money", "emd", "bid security")
                && containsAny(lower, "amount", "exempt", "bg", "bank guarantee", "demand draft", "rtgs", "neft", "rs.", "inr", "$", "usd"));
    }

    private boolean isBidderRoleEligibilityStatement(String lower) {
        return containsAny(lower, "eligible to bid", "eligible bidder", "shall be eligible",
                "only registered", "manufacturer (oem) or authorized dealer");
    }

    private boolean isTenderFeeClause(String lower, String heading) {
        return containsAny(lower, "tender fee", "tender document fee", "cost of tender", "document cost",
                "processing fee", "bid processing fee", "non-refundable fee")
                || (containsAny(heading, "tender fee", "cost of tender", "processing fee")
                && containsAny(lower, "rs.", "inr", "$", "usd", "non-refundable", "demand draft", "online"));
    }

    private boolean isBidValidityClause(String lower, String heading) {
        return containsAny(lower, "bid validity", "validity of bid", "validity of offer", "offer shall remain valid",
                "bid shall remain valid", "valid for a period", "validity extension", "extend the period of bid validity")
                || (containsAny(heading, "bid validity", "validity of tender")
                && containsAny(lower, "days", "months", "extend"));
    }

    private boolean isPreBidClause(String lower, String heading) {
        return containsAny(lower, "pre-bid meeting", "pre bid meeting", "pre-bid conference", "pre bid conference")
                || (containsAny(heading, "pre-bid", "pre bid") && containsAny(lower, "date", "venue", "location", "held at", "online"));
    }

    private boolean isClarificationClause(String lower, String heading) {
        return containsAny(lower, "clarification deadline", "seeking clarification", "last date for clarification",
                "pre-bid queries", "queries shall be submitted", "submission of clarification")
                || (containsAny(heading, "clarification") && containsAny(lower, "last date", "deadline", "before", "on or before"));
    }

    private boolean isSubmissionScheduleClause(String lower, String heading) {
        if (containsAny(lower, "bid submission deadline", "last date of bid submission", "last date for submission",
                "due date for submission", "bid submission end date", "closing date for bid", "submission start date",
                "bid opening date", "opening of technical bid", "technical bid opening",
                "financial bid opening", "opening of financial bid", "price bid opening")) {
            return true;
        }
        return containsAny(heading, "critical dates", "key dates", "bid schedule", "schedule of tender", "important dates", "submission")
                && containsAny(lower, "submission", "opening", "start date", "end date", "due date", "deadline", "last date");
    }

    private boolean isFinancialClause(String lower, String heading) {
        return containsAny(lower, "annual turnover", "average turnover", "minimum turnover", "net worth",
                "positive net worth", "solvency", "bank solvency", "credit facility", "working capital",
                "audited financial statement", "audited balance sheet", "profit and loss", "ca certificate",
                "chartered accountant", "financial qualification", "financial capacity")
                || (containsAny(heading, "financial qualification", "financial criteria", "financial eligibility")
                && containsAny(lower, "crore", "lakh", "million", "rs.", "inr", "usd", "financial year", "fy"));
    }

    private boolean isConsortiumClause(String lower, String heading) {
        return containsAny(lower, "consortium", "joint venture", "jv partner", "participating in jv", "lead member", "lead partner")
                && containsAny(lower, "eligible", "permitted", "allowed", "not allowed", "prohibited",
                "share", "requirement", "turnover", "experience", "agreement", "maximum members",
                "jointly and severally", "board resolution", "submit", "shall");
    }

    private boolean isExperienceOrSimilarWorkClause(String lower, String heading) {
        return containsAny(lower, "similar work", "similar project", "completed work", "completed project",
                "satisfactorily completed", "work experience", "past experience", "years of experience",
                "years experience", "previous work", "government organization", "psu", "public sector",
                "completion certificate", "performance certificate", "satisfactory performance", "client reference");
    }

    private boolean isTechnicalQualificationClause(String lower, String heading) {
        return containsAny(lower, "technical qualification", "technical eligibility", "iso 9001", "iso 14001",
                "ohsas", "api ", "bis license", "testing facility", "manufacturing capacity", "technical capability",
                "qualified engineer", "key personnel")
                || (containsAny(heading, "technical qualification", "technical criteria")
                && containsAny(lower, "must", "shall", "minimum", "required", "experience", "certified"));
    }

    private boolean isRegistrationClause(String lower, String heading) {
        return containsAny(lower, "gst registration", "gstin", "pan card", "epf", "esic", "contractor license",
                "electrical license", "msme registration", "nsic", "company registration", "certificate of incorporation",
                "partnership deed", "factory license", "trade license", "statutory registration")
                && !isDocumentChecklistListOnly(lower);
    }

    private boolean isDocumentRequirementClause(String lower, String heading) {
        return isDocumentChecklistListOnly(lower)
                || containsAny(lower, "bidder shall submit", "documents to be submitted", "following documents",
                "enclose the following", "upload the following", "mandatory documents", "supporting documents",
                "self-attested copy", "notarized affidavit", "power of attorney", "oem authorization",
                "manufacturer authorization", "authorization letter", "technical compliance statement",
                "undertaking", "declaration", "audited balance sheets", "work order", "completion certificate")
                || containsAny(heading, "document required", "documents to be submitted", "check list", "checklist", "enclosures");
    }

    private boolean isDocumentChecklistListOnly(String lower) {
        return containsAny(lower, "copy of ", "scanned copy of ", "submit ", "enclose ", "upload ", "furnish ")
                && containsAny(lower, "certificate", "license", "registration", "gst", "pan", "epf", "esic",
                "balance sheet", "affidavit", "power of attorney", "board resolution", "authorization",
                "work order", "receipt", "compliance statement");
    }

    private boolean isGeneralEligibilityClause(String lower, String heading) {
        return containsAny(lower, "eligible bidder", "eligible to bid", "shall be eligible", "eligibility criteria",
                "not been blacklisted", "debarred", "blacklisted", "registered in india", "conflict of interest",
                "sole proprietor", "manufacturer or authorized dealer", "registered manufacturer", "bidders must be",
                "only registered")
                || containsAny(heading, "eligibility criteria", "pre-qualification", "prequalification", "pqc");
    }

    private boolean isGeneralBidCondition(String lower, String heading) {
        return (containsAny(lower, "blacklisting", "arbitration", "jurisdiction", "performance security",
                "performance bank guarantee", "liquidated damages", "defect liability", "bidder disqualification",
                "right to accept or reject", "conditional bid", "alternative bid")
                && containsAny(lower, "bid", "tender", "bidder", "disqualif", "reject"))
                || (containsAny(lower, "bidders may", "bidder may")
                && containsAny(lower, "for general information", "for information only", "indicative only", "inspect site", "site inspection"));
    }

    private String extractClauseNumber(String text) {
        Matcher m = CLAUSE_NO_PATTERN.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private ClassificationResult accepted(
            BidConditionCategory category,
            RequirementLevel level,
            BidderApplicability applicability,
            String clauseNumber,
            String conf,
            String notes) {
        return new ClassificationResult(category, level, applicability, clauseNumber, new BigDecimal(conf), false, notes);
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    public record ClassificationResult(
            BidConditionCategory category,
            RequirementLevel requirementLevel,
            BidderApplicability applicability,
            String clauseNumber,
            BigDecimal confidence,
            boolean rejectedAsFalsePositive,
            String reason) {
        static ClassificationResult rejected(String reason) {
            return new ClassificationResult(null, RequirementLevel.NOT_STATED, BidderApplicability.ALL_BIDDERS,
                    null, BigDecimal.ZERO, true, reason);
        }
    }
}

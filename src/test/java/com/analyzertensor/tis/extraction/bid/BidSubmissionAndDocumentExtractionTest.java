package com.analyzertensor.tis.extraction.bid;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.classification.DocumentClassificationService;
import com.analyzertensor.tis.classification.PrecedenceRankResolver;
import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.RequirementLevel;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.common.enums.SubmissionDateType;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.extraction.bid.BidConditionValidationService.ValidatedBidExtraction;
import com.analyzertensor.tis.extraction.bid.BidEligibilityExtractionService.ExtractionDraftBatch;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.BidConditionCandidate;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.DocumentRequirementCandidate;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.PendingBidWarning;
import com.analyzertensor.tis.normalization.DateNormalizationService;
import com.analyzertensor.tis.normalization.MonetaryNormalizationService;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BidSubmissionAndDocumentExtractionTest {

    private final PrecedenceRankResolver rankResolver = new PrecedenceRankResolver();
    private final DocumentClassificationService docClassifier = new DocumentClassificationService(rankResolver);
    private final BidConditionClassificationService conditionClassifier = new BidConditionClassificationService();
    private final MonetaryNormalizationService monetaryService = new MonetaryNormalizationService();
    private final DateNormalizationService dateService = new DateNormalizationService();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final FinancialQualificationExtractionService financialExtractor =
            new FinancialQualificationExtractionService(monetaryService, dateService);

    private final BidEligibilityExtractionService extractionService = new BidEligibilityExtractionService(
            docClassifier,
            conditionClassifier,
            new TechnicalQualificationExtractionService(monetaryService, dateService, conditionClassifier, financialExtractor),
            financialExtractor,
            new BidSubmissionExtractionService(monetaryService, dateService),
            new DocumentRequirementExtractionService(),
            objectMapper
    );

    private final BidConditionValidationService validationService = new BidConditionValidationService(rankResolver);

    @Test
    void extractsMultiConditionParagraphDatesTableFeesEmdValidityAndDocumentRequirements() throws Exception {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity nitDoc = sampleDoc(tender, "NIT_Schedule.pdf", DocumentRole.SPECIAL_CONDITIONS, (short) 2);

        String multiConditionParagraph =
                "1.1 Bidders must deposit EMD of Rs. 5,00,000 via RTGS/NEFT or Bank Guarantee (exempted for MSE/NSIC bidders). "
                        + "1.2 Non-refundable Tender Document Fee is Rs. 10,000 payable via Online e-Payment. "
                        + "1.3 The bid validity shall remain valid for 120 days and may be extended on mutual consent.";

        String tableJson = objectMapper.writeValueAsString(Map.of(
                "rows", List.of(
                        List.of("Particulars", "Date / Details"),
                        List.of("Bid Submission Start Date", "01-12-2026 10:00 hrs IST"),
                        List.of("Bid Submission Deadline", "20-12-2026 15:00 hrs IST"),
                        List.of("Pre-Bid Meeting", "08-12-2026 11:30 hrs IST Venue: Conference Hall B, Jal Bhavan"),
                        List.of("Last Date for Clarification", "10-12-2026 17:00 hrs IST"),
                        List.of("Technical Bid Opening Date", "21-12-2026 11:00 hrs IST"),
                        List.of("Financial Bid Opening Date", "28-12-2026 14:00 hrs IST")
                )
        ));

        ExtractedContentEntity paraSeg = sampleSegment(tender, nitDoc, 1, ContentKind.PARAGRAPH, SourceType.PDF_TEXT,
                "Notice Inviting Tender", multiConditionParagraph, null);
        ExtractedContentEntity tableSeg = sampleSegment(tender, nitDoc, 2, ContentKind.TABLE, SourceType.PDF_TABLE,
                "Critical Dates", "Critical Dates table", tableJson);

        ExtractedContentEntity mandatoryDocsSeg = sampleSegment(tender, nitDoc, 3, ContentKind.PARAGRAPH, SourceType.PDF_TEXT,
                "Documents to be Submitted",
                "2.1 Bidder shall upload mandatory copy of GST Registration, PAN Card, Power of Attorney, "
                        + "Audited Balance Sheets, Bank Solvency Certificate, Completion Certificates, Work Orders, "
                        + "Non-blacklisting Affidavit, and EMD Payment Proof in Cover-I Technical Bid.", null);
        ExtractedContentEntity optionalDocsSeg = sampleSegment(tender, nitDoc, 4, ContentKind.PARAGRAPH, SourceType.PDF_TEXT,
                "Documents to be Submitted",
                "2.2 Bidder may optionally submit technical brochures and OEM Authorization Letter if applicable.", null);

        ExtractionDraftBatch draft = extractionService.extractFromSegments(
                List.of(paraSeg, tableSeg, mandatoryDocsSeg, optionalDocsSeg), Map.of());

        BidConditionCandidate emd = findByCategory(draft.conditionCandidates(), BidConditionCategory.EMD);
        assertThat(emd.normalizedAmount()).isEqualByComparingTo(new BigDecimal("500000.00"));
        assertThat(emd.currencyCode()).isEqualTo("INR");
        assertThat(emd.paymentMethods()).contains("RTGS", "NEFT", "Bank Guarantee");
        assertThat(emd.exceptionsExemptions()).contains("MSE/NSIC");

        BidConditionCandidate fee = findByCategory(draft.conditionCandidates(), BidConditionCategory.TENDER_FEE);
        assertThat(fee.normalizedAmount()).isEqualByComparingTo(new BigDecimal("10000.00"));

        BidConditionCandidate validity = findByCategory(draft.conditionCandidates(), BidConditionCategory.BID_VALIDITY);
        assertThat(validity.durationValue()).isEqualTo(120);
        assertThat(validity.durationUnit()).isEqualTo("DAYS");

        assertThat(draft.conditionCandidates())
                .filteredOn(c -> c.eventDateType() != null)
                .extracting(BidConditionCandidate::eventDateType)
                .contains(
                        SubmissionDateType.SUBMISSION_START,
                        SubmissionDateType.SUBMISSION_DEADLINE,
                        SubmissionDateType.PRE_BID_MEETING,
                        SubmissionDateType.CLARIFICATION_DEADLINE,
                        SubmissionDateType.TECHNICAL_BID_OPENING,
                        SubmissionDateType.FINANCIAL_BID_OPENING
                );

        BidConditionCandidate preBid = draft.conditionCandidates().stream()
                .filter(c -> c.category() == BidConditionCategory.PRE_BID)
                .findFirst().orElseThrow();
        assertThat(preBid.locationText()).contains("Conference Hall B");

        // Verify mandatory vs optional/conditional document requirement distinction
        List<DocumentRequirementCandidate> docReqs = draft.documentRequirements();
        assertThat(docReqs).extracting(DocumentRequirementCandidate::documentName)
                .contains("GST Registration Certificate", "PAN Card", "Power of Attorney / Board Resolution",
                        "Audited Balance Sheets", "Bank Solvency Certificate", "Completion Certificates",
                        "Work Orders", "Affidavit / Self-Declaration", "EMD Payment Proof",
                        "OEM Authorization (MAF)");

        DocumentRequirementCandidate gst = docReqs.stream()
                .filter(d -> d.documentName().equals("GST Registration Certificate"))
                .findFirst().orElseThrow();
        assertThat(gst.requirementLevel()).isEqualTo(RequirementLevel.MANDATORY);
        assertThat(gst.submissionStage()).isEqualTo("Technical Bid (Cover-I)");

        DocumentRequirementCandidate oem = docReqs.stream()
                .filter(d -> d.documentName().equals("OEM Authorization (MAF)"))
                .findFirst().orElseThrow();
        assertThat(oem.requirementLevel()).isEqualTo(RequirementLevel.OPTIONAL);
    }

    @Test
    void detectsEqualPrecedenceConflictingDeadlinesWithoutDroppingEvidence() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity docA = sampleDoc(tender, "Spec_Part_A.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4);
        TenderDocumentEntity docB = sampleDoc(tender, "Spec_Part_B.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4);

        ExtractedContentEntity segA = sampleSegment(tender, docA, 1, ContentKind.PARAGRAPH, SourceType.PDF_TEXT,
                "Critical Dates", "Last date of bid submission: 20-12-2026 15:00 hrs IST.", null);
        ExtractedContentEntity segB = sampleSegment(tender, docB, 1, ContentKind.PARAGRAPH, SourceType.PDF_TEXT,
                "Critical Dates", "Last date of bid submission: 25-12-2026 15:00 hrs IST.", null);

        ExtractionDraftBatch draft = extractionService.extractFromSegments(List.of(segA, segB), Map.of());
        ValidatedBidExtraction validated = validationService.validateAndResolve(draft, List.of(), true);

        assertThat(validated.conditions()).hasSize(1);
        assertThat(validated.conditions().get(0).candidate().extractionStatus())
                .isEqualTo(BidConditionStatus.CONFLICTING);
        assertThat(validated.conditions().get(0).valueHistory()).hasSize(2);
        assertThat(validated.warnings()).extracting(PendingBidWarning::warningType)
                .contains(WarningType.CONFLICTING_DEADLINE);
    }

    @Test
    void detectsEqualPrecedenceFinancialConflictAndPreservesBothValues() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity docA = sampleDoc(tender, "Spec_Vol1.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4);
        TenderDocumentEntity docB = sampleDoc(tender, "Spec_Vol2.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4);

        ExtractedContentEntity segA = sampleSegment(tender, docA, 1, ContentKind.PARAGRAPH, SourceType.PDF_TEXT,
                "EMD Clause", "Bidders must deposit EMD of Rs. 5,00,000.", null);
        ExtractedContentEntity segB = sampleSegment(tender, docB, 1, ContentKind.PARAGRAPH, SourceType.PDF_TEXT,
                "EMD Clause", "Bidders must deposit EMD of Rs. 7,50,000.", null);

        ExtractionDraftBatch draft = extractionService.extractFromSegments(List.of(segA, segB), Map.of());
        ValidatedBidExtraction validated = validationService.validateAndResolve(draft, List.of(), true);

        assertThat(validated.conditions()).hasSize(1);
        assertThat(validated.conditions().get(0).candidate().extractionStatus())
                .isEqualTo(BidConditionStatus.CONFLICTING);
        assertThat(validated.conditions().get(0).valueHistory()).hasSize(2);
        assertThat(validated.warnings()).extracting(PendingBidWarning::warningType)
                .contains(WarningType.EQUAL_PRECEDENCE_CONFLICT);
    }

    private BidConditionCandidate findByCategory(List<BidConditionCandidate> list, BidConditionCategory category) {
        return list.stream().filter(c -> c.category() == category).findFirst().orElseThrow();
    }

    private TenderEntity sampleTender() {
        Instant now = Instant.now();
        return new TenderEntity(UUID.randomUUID(), "TND-PH6-SUB", "Supply of Pumps", "Authority",
                TenderStatus.COMPLETED, now, now);
    }

    private TenderDocumentEntity sampleDoc(TenderEntity tender, String name, DocumentRole role, Short rank) {
        return new TenderDocumentEntity(UUID.randomUUID(), tender, name, "pdf", "application/pdf", 1024L,
                UUID.randomUUID().toString(), null, "storage/" + name, role, rank,
                IngestionStatus.PROCESSED, null, Instant.now());
    }

    private ExtractedContentEntity sampleSegment(
            TenderEntity tender,
            TenderDocumentEntity doc,
            int seq,
            ContentKind kind,
            SourceType srcType,
            String section,
            String text,
            String payload) {
        SourceReferenceEntity sr = new SourceReferenceEntity(UUID.randomUUID(), tender, doc, srcType,
                1, section, null, null, null, null, null, null, text, new BigDecimal("0.9400"));
        return new ExtractedContentEntity(UUID.randomUUID(), tender, doc, sr, kind,
                ExtractionMethod.PDFBOX_TEXT, SegmentProcessingStatus.EXTRACTED, seq, text, payload, false);
    }
}

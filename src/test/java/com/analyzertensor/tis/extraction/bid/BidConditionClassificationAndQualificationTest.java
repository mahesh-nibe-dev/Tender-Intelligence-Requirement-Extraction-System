package com.analyzertensor.tis.extraction.bid;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.classification.DocumentClassificationService;
import com.analyzertensor.tis.classification.PrecedenceRankResolver;
import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.common.enums.BidderApplicability;
import com.analyzertensor.tis.common.enums.ComparisonOperator;
import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.LogicalOperator;
import com.analyzertensor.tis.common.enums.RequirementLevel;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.extraction.bid.BidEligibilityExtractionService.ExtractionDraftBatch;
import com.analyzertensor.tis.extraction.bid.BidExtractionModels.BidConditionCandidate;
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

class BidConditionClassificationAndQualificationTest {

    private final PrecedenceRankResolver rankResolver = new PrecedenceRankResolver();
    private final DocumentClassificationService docClassifier = new DocumentClassificationService(rankResolver);
    private final BidConditionClassificationService conditionClassifier = new BidConditionClassificationService();
    private final MonetaryNormalizationService monetaryService = new MonetaryNormalizationService();
    private final DateNormalizationService dateService = new DateNormalizationService();

    private final FinancialQualificationExtractionService financialExtractor =
            new FinancialQualificationExtractionService(monetaryService, dateService);

    private final BidEligibilityExtractionService extractionService = new BidEligibilityExtractionService(
            docClassifier,
            conditionClassifier,
            new TechnicalQualificationExtractionService(monetaryService, dateService, conditionClassifier, financialExtractor),
            financialExtractor,
            new BidSubmissionExtractionService(monetaryService, dateService),
            new DocumentRequirementExtractionService(),
            new ObjectMapper()
    );

    @Test
    void extractsCompoundOrSimilarWorkOptionsWithoutFlatteningAndDistinguishesEachVsCombined() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity doc = sampleDoc(tender, "NIT_Eligibility.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4);

        ExtractedContentEntity seg = sampleSegment(tender, doc, 1, "Pre-Qualification Criteria",
                "3.1 Bidder must have completed during the last 5 years either (a) one similar work costing not less than Rs. 8 Crore, "
                        + "OR (b) two similar works each costing not less than Rs. 5 Crore, "
                        + "OR (c) three similar works of combined value Rs. 12 Crore with Government or PSU organizations.");

        ExtractionDraftBatch draft = extractionService.extractFromSegments(List.of(seg), Map.of());
        assertThat(draft.conditionCandidates()).hasSize(1);

        BidConditionCandidate compound = draft.conditionCandidates().get(0);
        assertThat(compound.category()).isEqualTo(BidConditionCategory.EXPERIENCE);
        assertThat(compound.logicalOperator()).isEqualTo(LogicalOperator.OR);
        assertThat(compound.durationValue()).isEqualTo(5);
        assertThat(compound.durationUnit()).isEqualTo("YEARS");
        assertThat(compound.children()).hasSize(3);

        BidConditionCandidate opt1 = compound.children().get(0);
        assertThat(opt1.requiredCount()).isEqualTo(1);
        assertThat(opt1.normalizedAmount()).isEqualByComparingTo(new BigDecimal("80000000.00"));

        BidConditionCandidate opt2 = compound.children().get(1);
        assertThat(opt2.requiredCount()).isEqualTo(2);
        assertThat(opt2.normalizedAmount()).isEqualByComparingTo(new BigDecimal("50000000.00"));
        assertThat(opt2.interpretationNotes()).contains("PER_PROJECT");

        BidConditionCandidate opt3 = compound.children().get(2);
        assertThat(opt3.requiredCount()).isEqualTo(3);
        assertThat(opt3.normalizedAmount()).isEqualByComparingTo(new BigDecimal("120000000.00"));
        assertThat(opt3.interpretationNotes()).contains("COMBINED_VALUE");
        assertThat(opt3.interpretationNotes()).contains("Government/PSU");
    }

    @Test
    void extractsFinancialTurnoverYearsNetWorthSolvencyConsortiumAndBidderRoles() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity doc = sampleDoc(tender, "Eligibility_Financial.pdf", DocumentRole.SPECIAL_CONDITIONS, (short) 2);

        List<ExtractedContentEntity> segments = List.of(
                sampleSegment(tender, doc, 1, "Financial Criteria",
                        "4.1 Average annual turnover of the bidder must be at least Rs. 15 Crore during FY 2021-22 to 2023-24 certified by CA certificate."),
                sampleSegment(tender, doc, 2, "Financial Criteria",
                        "4.2 Bidder must have positive net worth in the last 3 financial years as per audited balance sheets."),
                sampleSegment(tender, doc, 3, "Financial Criteria",
                        "4.3 Bidder shall submit a bank solvency certificate of not less than Rs. 4 Crore."),
                sampleSegment(tender, doc, 4, "Consortium Rules",
                        "5.1 In case of consortium, lead member shall meet at least 51% turnover requirement and consortium partner shall meet at least 25%."),
                sampleSegment(tender, doc, 5, "Eligibility",
                        "2.1 Only registered pump manufacturer (OEM) or authorized dealer with valid OEM authorization shall be eligible to bid.")
        );

        ExtractionDraftBatch draft = extractionService.extractFromSegments(segments, Map.of());
        assertThat(draft.conditionCandidates()).hasSizeGreaterThanOrEqualTo(5);

        BidConditionCandidate turnover = draft.conditionCandidates().stream()
                .filter(c -> "AVERAGE_ANNUAL_TURNOVER".equals(c.subType()))
                .findFirst().orElseThrow();
        assertThat(turnover.normalizedAmount()).isEqualByComparingTo(new BigDecimal("150000000.00"));
        assertThat(turnover.currencyCode()).isEqualTo("INR");
        assertThat(turnover.financialYearRange()).isEqualTo("2021-22 to 2023-24");
        assertThat(turnover.thresholdOperator()).isEqualTo(ComparisonOperator.GTE);

        BidConditionCandidate netWorth = draft.conditionCandidates().stream()
                .filter(c -> "NET_WORTH".equals(c.subType()))
                .findFirst().orElseThrow();
        assertThat(netWorth.durationValue()).isEqualTo(3);
        assertThat(netWorth.durationUnit()).isEqualTo("FINANCIAL_YEARS");
        assertThat(netWorth.valueDraft().normalizedValue()).isEqualTo("POSITIVE");

        BidConditionCandidate consortiumLead = draft.conditionCandidates().stream()
                .filter(c -> c.category() == BidConditionCategory.CONSORTIUM)
                .findFirst().orElseThrow();
        assertThat(consortiumLead.applicability()).isEqualTo(BidderApplicability.CONSORTIUM_LEAD);
        assertThat(consortiumLead.requirementLevel()).isEqualTo(RequirementLevel.CONDITIONAL);

        BidConditionCandidate roleRule = draft.conditionCandidates().stream()
                .filter(c -> c.category() == BidConditionCategory.ELIGIBILITY)
                .findFirst().orElseThrow();
        assertThat(roleRule.applicability()).isEqualTo(BidderApplicability.AUTHORIZED_DEALER);
    }

    @Test
    void rejectsFalsePositiveEstimatePumpParamsAndContractDurationProseAndFlagsAmbiguousClause() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity doc = sampleDoc(tender, "General_Scope.pdf", DocumentRole.TECHNICAL_SPECIFICATION, (short) 4);

        List<ExtractedContentEntity> segments = List.of(
                // Must NOT become FINANCIAL_QUALIFICATION turnover!
                sampleSegment(tender, doc, 1, "Scope", "Estimated cost of the work put to tender is Rs. 25 Crore."),
                // Must NOT become BID_CONDITION!
                sampleSegment(tender, doc, 2, "Pump Spec", "Pump rated flow rate shall be >= 250 m3/h and total dynamic head 40 m."),
                // Must NOT become SUBMISSION_DEADLINE!
                sampleSegment(tender, doc, 3, "Contract Period", "Contract completion period of the project shall be 18 months."),
                // Vague financial clause without figure -> REQUIRES_REVIEW
                sampleSegment(tender, doc, 4, "Financial Criteria", "Bidder shall have adequate turnover and financial capacity as applicable.")
        );

        ExtractionDraftBatch draft = extractionService.extractFromSegments(segments, Map.of());
        assertThat(draft.conditionCandidates()).hasSize(1);
        BidConditionCandidate vague = draft.conditionCandidates().get(0);
        assertThat(vague.category()).isEqualTo(BidConditionCategory.FINANCIAL_QUALIFICATION);
        assertThat(vague.extractionStatus()).isEqualTo(BidConditionStatus.REQUIRES_REVIEW);
    }

    @Test
    void extractsCompoundAndConditionAverageVsMinimumTurnoverAndAllBidderRoles() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity doc = sampleDoc(tender, "Commercial_Terms.pdf", DocumentRole.SPECIAL_CONDITIONS, (short) 2);

        List<ExtractedContentEntity> segments = List.of(
                sampleSegment(tender, doc, 1, "Compound Eligibility",
                        "3.2 Minimum 5 years experience in pumping works AND average annual turnover of Rs. 10 Crore during last 3 financial years."),
                sampleSegment(tender, doc, 2, "Financial Criteria",
                        "4.4 Minimum annual turnover of USD 2 Million during FY 2022-23 to 2024-25."),
                sampleSegment(tender, doc, 3, "Bidder Applicability",
                        "2.2 Registered Manufacturer (OEM) of centrifugal pumps shall be eligible."),
                sampleSegment(tender, doc, 4, "Bidder Applicability",
                        "2.3 Valid Class-A Registered Contractor license is mandatory for civil installation."),
                sampleSegment(tender, doc, 5, "Consortium Rules",
                        "5.2 Other partner / consortium partner shall submit board resolution if participating in JV."),
                sampleSegment(tender, doc, 6, "General Notes",
                        "Note: Bidders may optionally inspect site for general information only.")
        );

        ExtractionDraftBatch draft = extractionService.extractFromSegments(segments, Map.of());

        BidConditionCandidate andCond = draft.conditionCandidates().stream()
                .filter(c -> c.logicalOperator() == LogicalOperator.AND)
                .findFirst().orElseThrow();
        assertThat(andCond.children()).hasSize(2);
        assertThat(andCond.children().get(0).category()).isEqualTo(BidConditionCategory.EXPERIENCE);
        assertThat(andCond.children().get(0).durationValue()).isEqualTo(5);
        assertThat(andCond.children().get(1).category()).isEqualTo(BidConditionCategory.FINANCIAL_QUALIFICATION);
        assertThat(andCond.children().get(1).normalizedAmount()).isEqualByComparingTo(new BigDecimal("100000000.00"));

        BidConditionCandidate minTurnover = draft.conditionCandidates().stream()
                .filter(c -> "MINIMUM_ANNUAL_TURNOVER".equals(c.subType()))
                .findFirst().orElseThrow();
        assertThat(minTurnover.currencyCode()).isEqualTo("USD");
        assertThat(minTurnover.normalizedAmount()).isEqualByComparingTo(new BigDecimal("2000000.00"));

        assertThat(draft.conditionCandidates())
                .extracting(BidConditionCandidate::applicability)
                .contains(BidderApplicability.MANUFACTURER, BidderApplicability.CONTRACTOR,
                        BidderApplicability.CONSORTIUM_PARTNER);

        assertThat(draft.conditionCandidates())
                .extracting(BidConditionCandidate::requirementLevel)
                .contains(RequirementLevel.INFORMATIONAL, RequirementLevel.CONDITIONAL);
    }

    private TenderEntity sampleTender() {
        Instant now = Instant.now();
        return new TenderEntity(UUID.randomUUID(), "TND-PH6-UNIT", "Water Supply", "WRD", TenderStatus.COMPLETED, now, now);
    }

    private TenderDocumentEntity sampleDoc(TenderEntity tender, String name, DocumentRole role, Short rank) {
        return new TenderDocumentEntity(UUID.randomUUID(), tender, name, "pdf", "application/pdf", 1024L,
                UUID.randomUUID().toString(), null, "storage/" + name, role, rank,
                IngestionStatus.PROCESSED, null, Instant.now());
    }

    private ExtractedContentEntity sampleSegment(
            TenderEntity tender, TenderDocumentEntity doc, int seq, String section, String text) {
        SourceReferenceEntity sr = new SourceReferenceEntity(UUID.randomUUID(), tender, doc, SourceType.PDF_TEXT,
                1, section, null, null, null, null, null, null, text, new BigDecimal("0.9400"));
        return new ExtractedContentEntity(UUID.randomUUID(), tender, doc, sr, ContentKind.PARAGRAPH,
                ExtractionMethod.PDFBOX_TEXT, SegmentProcessingStatus.EXTRACTED, seq, text, null, false);
    }
}

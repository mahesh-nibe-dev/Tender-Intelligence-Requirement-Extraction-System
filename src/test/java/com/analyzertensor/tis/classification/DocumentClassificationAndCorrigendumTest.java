package com.analyzertensor.tis.classification;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.classification.DocumentClassificationService.DocumentClassificationResult;
import com.analyzertensor.tis.common.enums.ContentKind;
import com.analyzertensor.tis.common.enums.CorrigendumType;
import com.analyzertensor.tis.common.enums.DocumentRole;
import com.analyzertensor.tis.common.enums.ExtractionMethod;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.SegmentProcessingStatus;
import com.analyzertensor.tis.common.enums.SourceType;
import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.corrigendum.CorrigendumIdentificationService;
import com.analyzertensor.tis.corrigendum.CorrigendumIdentificationService.ClassifiedDocumentInput;
import com.analyzertensor.tis.corrigendum.CorrigendumIdentificationService.IdentificationResult;
import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DocumentClassificationAndCorrigendumTest {

    private final PrecedenceRankResolver rankResolver = new PrecedenceRankResolver();
    private final DocumentClassificationService classificationService = new DocumentClassificationService(rankResolver);
    private final CorrigendumIdentificationService identificationService = new CorrigendumIdentificationService();

    @Test
    void assignsPrecedenceRanksAcrossAllContractualRoles() {
        assertThat(rankResolver.resolveRank(DocumentRole.CORRIGENDUM)).isEqualTo((short) 1);
        assertThat(rankResolver.resolveRank(DocumentRole.SPECIAL_CONDITIONS)).isEqualTo((short) 2);
        assertThat(rankResolver.resolveRank(DocumentRole.DATA_SHEET)).isEqualTo((short) 3);
        assertThat(rankResolver.resolveRank(DocumentRole.TECHNICAL_SPECIFICATION)).isEqualTo((short) 4);
        assertThat(rankResolver.resolveRank(DocumentRole.DRAWING)).isEqualTo((short) 5);
        assertThat(rankResolver.resolveRank(DocumentRole.BOQ)).isEqualTo((short) 6);
        assertThat(rankResolver.resolveRank(DocumentRole.GENERAL_CONDITIONS)).isEqualTo((short) 7);
        assertThat(rankResolver.resolveRank(DocumentRole.STANDARD_CODE)).isEqualTo((short) 8);
        assertThat(rankResolver.resolveRank(DocumentRole.UNKNOWN)).isNull();
        assertThat(rankResolver.comparePrecedence((short) 3, (short) 6)).isNegative();
        assertThat(rankResolver.comparePrecedence((short) 8, null)).isNegative();
    }

    @Test
    void identifiesCorrigendumVariantsWithoutFalsePositivesOnRevisionProse() {
        TenderEntity tender = sampleTender();

        TenderDocumentEntity corrDoc = sampleDoc(tender, "Corrigendum_No_2.pdf", Instant.parse("2026-02-10T10:00:00Z"));
        List<ExtractedContentEntity> corrContent = List.of(sampleSegment(
                tender, corrDoc, "Corrigendum No. 2\nDated: 2026-02-10\nFlow Rate revised to 150 m3/h"));

        DocumentClassificationResult corrCls = classificationService.classify(corrDoc, corrContent);
        assertThat(corrCls.role()).isEqualTo(DocumentRole.CORRIGENDUM);
        assertThat(corrCls.precedenceRank()).isEqualTo((short) 1);
        assertThat(corrCls.corrigendumLike()).isTrue();
        assertThat(corrCls.corrigendumType()).isEqualTo(CorrigendumType.CORRIGENDUM);
        assertThat(corrCls.referenceNumber()).isEqualTo("2");
        assertThat(corrCls.issueDate()).isEqualTo(LocalDate.of(2026, 2, 10));

        // Technical specification mentioning "document revision history" and "price revision" must NOT become a corrigendum.
        TenderDocumentEntity specDoc = sampleDoc(tender, "Pump_Technical_Specification.pdf", Instant.parse("2026-01-05T10:00:00Z"));
        List<ExtractedContentEntity> specContent = List.of(sampleSegment(
                tender, specDoc,
                "Technical Specification Section 4\nDocument Revision History: Rev 0\nSubject to price revision clause and amendment to Indian Standard IS 1520."));

        DocumentClassificationResult specCls = classificationService.classify(specDoc, specContent);
        assertThat(specCls.role()).isEqualTo(DocumentRole.TECHNICAL_SPECIFICATION);
        assertThat(specCls.precedenceRank()).isEqualTo((short) 4);
        assertThat(specCls.corrigendumLike()).isFalse();
    }

    @Test
    void missingPublicationDateAndReferenceNumberEmitWarningsWithoutInventingValues() {
        TenderEntity tender = sampleTender();
        TenderDocumentEntity doc1 = sampleDoc(tender, "Addendum_Two.pdf", Instant.parse("2026-02-02T10:00:00Z"));
        TenderDocumentEntity doc2 = sampleDoc(tender, "Corrigendum_Sheet.pdf", Instant.parse("2026-02-01T10:00:00Z"));

        DocumentClassificationResult cls1 = classificationService.classify(doc1, List.of(
                sampleSegment(tender, doc1, "Addendum No. 02\nDated: 02 Feb 2026\nHead revised to 55 m.")));
        DocumentClassificationResult cls2 = classificationService.classify(doc2, List.of(
                sampleSegment(tender, doc2, "Corrigendum Notice\nQuantity revised to 3 Nos.")));

        assertThat(cls2.corrigendumLike()).isTrue();
        assertThat(cls2.issueDate()).isNull();
        assertThat(cls2.referenceNumber()).isNull();

        IdentificationResult result = identificationService.identify(tender, List.of(
                new ClassifiedDocumentInput(doc1, cls1, List.of()),
                new ClassifiedDocumentInput(doc2, cls2, List.of())
        ));

        assertThat(result.corrigenda()).hasSize(2);
        assertThat(result.corrigenda().get(0).entity().getDocument().getId()).isEqualTo(doc2.getId());
        assertThat(result.corrigenda().get(0).entity().getSequenceOrder()).isEqualTo(1);
        assertThat(result.corrigenda().get(1).entity().getSequenceOrder()).isEqualTo(2);
        assertThat(result.warnings())
                .extracting(CorrigendumIdentificationService.PendingResolutionWarning::warningType)
                .contains(WarningType.MISSING_PUBLICATION_DATE, WarningType.MISSING_REFERENCE_NUMBER);
    }

    private TenderEntity sampleTender() {
        Instant now = Instant.now();
        return new TenderEntity(UUID.randomUUID(), "TND-2026-01", "Water Pumping Station", "Municipal Corp",
                TenderStatus.INGESTED, now, now);
    }

    private TenderDocumentEntity sampleDoc(TenderEntity tender, String filename, Instant uploadedAt) {
        return new TenderDocumentEntity(
                UUID.randomUUID(), tender, filename, "pdf", "application/pdf", 1024L,
                UUID.randomUUID().toString(), null, "storage/" + filename,
                DocumentRole.UNKNOWN, null, IngestionStatus.INGESTED, null, uploadedAt);
    }

    private ExtractedContentEntity sampleSegment(TenderEntity tender, TenderDocumentEntity doc, String text) {
        SourceReferenceEntity sr = new SourceReferenceEntity(
                UUID.randomUUID(), tender, doc, SourceType.PDF_TEXT, 1, "Header",
                null, null, null, null, null, null, text, new BigDecimal("0.9500"));
        return new ExtractedContentEntity(
                UUID.randomUUID(), tender, doc, sr, ContentKind.PARAGRAPH,
                ExtractionMethod.PDFBOX_TEXT, SegmentProcessingStatus.EXTRACTED, 1, text, null, false);
    }
}

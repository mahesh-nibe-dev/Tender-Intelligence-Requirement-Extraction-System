package com.analyzertensor.tis.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.common.enums.SupportedFileFormat;
import com.analyzertensor.tis.ingestion.TestFileFixtures;
import com.analyzertensor.tis.ingestion.config.IngestionProperties;
import com.analyzertensor.tis.ingestion.service.FileValidationService.ValidationOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class FileValidationServiceTest {

    private FileValidationService validationService;

    @BeforeEach
    void setUp() {
        IngestionProperties props = new IngestionProperties();
        props.setMaxFileSizeBytes(16_384L);
        validationService = new FileValidationService(props, new ChecksumService());
    }

    @Test
    void acceptsAllSupportedFormatsAndGenericOctetStreamMime() throws Exception {
        assertValid("spec.pdf", "application/pdf", TestFileFixtures.validPdf("A"), SupportedFileFormat.PDF);
        assertValid("boq.xlsx", "application/octet-stream", TestFileFixtures.validXlsx("B"), SupportedFileFormat.XLSX);
        assertValid("legacy.xls", "application/vnd.ms-excel", TestFileFixtures.validXls("C"), SupportedFileFormat.XLS);
        assertValid("scan.png", "image/png", TestFileFixtures.validPng(0x112233), SupportedFileFormat.PNG);
        assertValid("drawing.jpeg", "image/jpeg", TestFileFixtures.validJpg(0x445566), SupportedFileFormat.JPG);
    }

    @Test
    void rejectsEmptyUnsupportedOversizedAndTraversalFiles() {
        ValidationOutcome empty = validationService.validate(
                new MockMultipartFile("files", "empty.pdf", "application/pdf", new byte[0]));
        assertInvalid(empty, IngestionStatus.FAILED, "empty");

        ValidationOutcome unsupported = validationService.validate(
                new MockMultipartFile("files", "notes.docx", "application/octet-stream", new byte[]{1, 2, 3}));
        assertInvalid(unsupported, IngestionStatus.UNSUPPORTED, "Unsupported");

        ValidationOutcome traversal = validationService.validate(
                new MockMultipartFile("files", "../../evil.pdf", "application/pdf", TestFileFixtures.validPdf("X")));
        assertInvalid(traversal, IngestionStatus.FAILED, "disallowed path");

        byte[] oversized = new byte[16_385];
        ValidationOutcome tooLarge = validationService.validate(
                new MockMultipartFile("files", "big.pdf", "application/pdf", oversized));
        assertInvalid(tooLarge, IngestionStatus.FAILED, "maximum allowed size");
    }

    @Test
    void rejectsCorruptAndMimeSignatureSpoofedFiles() throws Exception {
        ValidationOutcome spoofedPdf = validationService.validate(
                new MockMultipartFile("files", "fake.pdf", "application/pdf", TestFileFixtures.validPng(0x111111)));
        assertInvalid(spoofedPdf, IngestionStatus.FAILED, "PDF signature");

        ValidationOutcome mismatchedMime = validationService.validate(
                new MockMultipartFile("files", "real.pdf", "image/png", TestFileFixtures.validPdf("A")));
        assertInvalid(mismatchedMime, IngestionStatus.FAILED, "does not match");

        ValidationOutcome corruptPdf = validationService.validate(
                new MockMultipartFile("files", "broken.pdf", "application/pdf", TestFileFixtures.corruptPdf()));
        assertInvalid(corruptPdf, IngestionStatus.FAILED, "%%EOF");

        ValidationOutcome wrongZip = validationService.validate(
                new MockMultipartFile("files", "renamed.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        TestFileFixtures.nonWorkbookZip()));
        assertInvalid(wrongZip, IngestionStatus.FAILED, "XLSX workbook");

        ValidationOutcome corruptPng = validationService.validate(
                new MockMultipartFile("files", "broken.png", "image/png", TestFileFixtures.corruptPng()));
        assertInvalid(corruptPng, IngestionStatus.FAILED, "PNG image");

        ValidationOutcome corruptJpg = validationService.validate(
                new MockMultipartFile("files", "broken.jpg", "image/jpeg", TestFileFixtures.corruptJpg()));
        assertInvalid(corruptJpg, IngestionStatus.FAILED, "JPEG");
    }

    private void assertValid(String name, String mime, byte[] bytes, SupportedFileFormat expectedFormat) {
        ValidationOutcome outcome = validationService.validate(new MockMultipartFile("files", name, mime, bytes));
        assertThat(outcome).isInstanceOf(ValidationOutcome.Valid.class);
        ValidationOutcome.Valid valid = (ValidationOutcome.Valid) outcome;
        assertThat(valid.format()).isEqualTo(expectedFormat);
        assertThat(valid.sha256Checksum()).hasSize(64);
    }

    private void assertInvalid(ValidationOutcome outcome, IngestionStatus expectedStatus, String expectedMessagePart) {
        assertThat(outcome).isInstanceOf(ValidationOutcome.Invalid.class);
        ValidationOutcome.Invalid invalid = (ValidationOutcome.Invalid) outcome;
        assertThat(invalid.failureStatus()).isEqualTo(expectedStatus);
        assertThat(invalid.reason()).containsIgnoringCase(expectedMessagePart);
    }
}

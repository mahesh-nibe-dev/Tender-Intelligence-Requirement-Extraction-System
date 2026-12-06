package com.analyzertensor.tis.extraction.pump;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.extraction.pump.PumpQuantityExtractionService.QuantityInterpretation;
import org.junit.jupiter.api.Test;

class PumpQuantityExtractionServiceTest {

    private final PumpQuantityExtractionService service = new PumpQuantityExtractionService();

    @Test
    void interpretsTotalWorkingAndStandbyFormatsCorrectly() {
        QuantityInterpretation nos = service.extract("2 Nos.");
        assertThat(nos.totalQuantity()).isEqualTo(2);
        assertThat(nos.workingCount()).isNull();
        assertThat(nos.standbyCount()).isNull();
        assertThat(nos.status()).isEqualTo(ExtractionValueStatus.EXTRACTED);

        QuantityInterpretation compact = service.extract("2W + 1S");
        assertThat(compact.totalQuantity()).isEqualTo(3);
        assertThat(compact.workingCount()).isEqualTo(2);
        assertThat(compact.standbyCount()).isEqualTo(1);
        assertThat(compact.status()).isEqualTo(ExtractionValueStatus.EXTRACTED);

        QuantityInterpretation words = service.extract("2 Working + 1 Standby");
        assertThat(words.totalQuantity()).isEqualTo(3);
        assertThat(words.workingCount()).isEqualTo(2);
        assertThat(words.standbyCount()).isEqualTo(1);

        QuantityInterpretation duty = service.extract("1 Duty + 1 Standby");
        assertThat(duty.totalQuantity()).isEqualTo(2);
        assertThat(duty.workingCount()).isEqualTo(1);
        assertThat(duty.standbyCount()).isEqualTo(1);

        QuantityInterpretation english = service.extract("Three pumps, two operating and one standby");
        assertThat(english.totalQuantity()).isEqualTo(3);
        assertThat(english.workingCount()).isEqualTo(2);
        assertThat(english.standbyCount()).isEqualTo(1);
        assertThat(english.status()).isEqualTo(ExtractionValueStatus.EXTRACTED);
    }

    @Test
    void flagsInternalQuantityContradictionsAndMissingValues() {
        QuantityInterpretation conflict = service.extract("4 Nos. (2W + 1S)");
        assertThat(conflict.status()).isEqualTo(ExtractionValueStatus.CONFLICTING);
        assertThat(conflict.totalQuantity()).isEqualTo(4);
        assertThat(conflict.workingCount()).isEqualTo(2);
        assertThat(conflict.standbyCount()).isEqualTo(1);
        assertThat(conflict.conflictNote()).contains("conflicts");

        QuantityInterpretation missing = service.extract("NOT_STATED");
        assertThat(missing.status()).isEqualTo(ExtractionValueStatus.NOT_STATED);
        assertThat(missing.totalQuantity()).isNull();
    }
}

package com.analyzertensor.tis.normalization;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.common.enums.ExtractionValueStatus;
import com.analyzertensor.tis.normalization.UnitNormalizationService.NormalizedParameterValue;
import org.junit.jupiter.api.Test;

class UnitNormalizationServiceTest {

    private final UnitNormalizationService service = new UnitNormalizationService();

    @Test
    void normalizesFlowHeadPowerPressureTemperatureAndElectricalUnitsWhilePreservingRaw() {
        NormalizedParameterValue flow = service.normalize("flow_rate", "100 L/s", null);
        assertThat(flow.rawValue()).isEqualTo("100 L/s");
        assertThat(flow.unitOriginal()).isEqualTo("L/s");
        assertThat(flow.unitNormalized()).isEqualTo("m3/h");
        assertThat(flow.normalizedNumeric()).isEqualByComparingTo("360");

        NormalizedParameterValue head = service.normalize("total_head", "100 ft", null);
        assertThat(head.unitNormalized()).isEqualTo("m");
        assertThat(head.normalizedNumeric()).isEqualByComparingTo("30.48");

        NormalizedParameterValue power = service.normalize("motor_power", "100 HP", null);
        assertThat(power.unitNormalized()).isEqualTo("kW");
        assertThat(power.normalizedNumeric()).isEqualByComparingTo("74.57");

        NormalizedParameterValue pressure = service.normalize("operating_pressure", "250", "kPa");
        assertThat(pressure.unitOriginal()).isEqualTo("kPa");
        assertThat(pressure.unitNormalized()).isEqualTo("bar");
        assertThat(pressure.normalizedNumeric()).isEqualByComparingTo("2.5");

        NormalizedParameterValue temp = service.normalize("operating_temperature", "77 F", null);
        assertThat(temp.unitNormalized()).isEqualTo("°C");
        assertThat(temp.normalizedNumeric()).isEqualByComparingTo("25");
    }

    @Test
    void handlesMissingValuesAndRefusesUnsafeOrUnsupportedConversions() {
        NormalizedParameterValue missing = service.normalize("npshr", "N/A", "m");
        assertThat(missing.status()).isEqualTo(ExtractionValueStatus.NOT_STATED);
        assertThat(missing.rawValue()).isEqualTo("NOT_STATED");

        NormalizedParameterValue unsafeHead = service.normalize("total_head", "5 bar", null);
        assertThat(unsafeHead.unitWarning()).isTrue();
        assertThat(unsafeHead.normalizedNumeric()).isNull();
        assertThat(unsafeHead.rawValue()).isEqualTo("5 bar");
        assertThat(unsafeHead.interpretationNotes()).contains("Unsupported");

        NormalizedParameterValue range = service.normalize("flow_rate", "120 - 180 m3/h", null);
        assertThat(range.status()).isEqualTo(ExtractionValueStatus.EXTRACTED);
        assertThat(range.normalizedNumeric()).isNull();
        assertThat(range.rawValue()).isEqualTo("120 - 180 m3/h");
    }
}

package com.analyzertensor.tis.extraction.pump;

import static org.assertj.core.api.Assertions.assertThat;

import com.analyzertensor.tis.common.enums.EquipmentType;
import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.extraction.pump.EquipmentClassifierService.ClassificationResult;
import org.junit.jupiter.api.Test;

class EquipmentClassifierServiceTest {

    private final EquipmentClassifierService classifier = new EquipmentClassifierService();

    @Test
    void recognizesDiversePumpTerminologyAndAliases() {
        assertPump("Horizontal Split Case Centrifugal Pump (P-101)", "Flow 450 m3/h, TDH 42 m", PumpCategory.CENTRIFUGAL);
        assertPump("Submersible Dewatering Pump Set", "15 kW, 2W+1S", PumpCategory.SUBMERSIBLE);
        assertPump("Vertical Turbine Intake Pump", "Capacity 600 m3/h", PumpCategory.VERTICAL_TURBINE);
        assertPump("Chemical Dosing Pump", "Diaphragm metering 120 LPH", PumpCategory.DOSING_METERING);
        assertPump("Main Electric Fire-Fighting Pump", "2850 LPM at 70 m head", PumpCategory.FIRE_FIGHTING);
        assertPump("Return Sludge Transfer Pump", "Non-clog impeller, 30 kW", PumpCategory.SLUDGE_SEWAGE);
        assertPump("Hydro-pneumatic Booster Pump", "Duty/standby 2W+1S", PumpCategory.BOOSTER_TRANSFER);
    }

    @Test
    void separatesNonPumpEquipmentAndRejectsFalsePositivePumpProse() {
        assertThat(classifier.classify("Cast Iron Sluice Valve DN300", "Manual gear operated").equipmentType())
                .isEqualTo(EquipmentType.VALVE);
        assertThat(classifier.classify("EOT Crane 5 Ton Capacity", "Located inside pump house").equipmentType())
                .isEqualTo(EquipmentType.CRANE_HOIST);
        assertThat(classifier.classify("Roots Air Blower", "Capacity 500 Nm3/hr").equipmentType())
                .isEqualTo(EquipmentType.BLOWER);
        assertThat(classifier.classify("MCC Electrical Control Panel", "415V IP54").equipmentType())
                .isEqualTo(EquipmentType.ELECTRICAL_PANEL);
        assertThat(classifier.classify("Electromagnetic Flow Meter", "DN250 4-20mA").equipmentType())
                .isEqualTo(EquipmentType.INSTRUMENT);
        assertThat(classifier.classify("Spare Induction Motor 45 kW", "IE3 1480 RPM").equipmentType())
                .isEqualTo(EquipmentType.MOTOR_STANDALONE);

        // False-positive sentences mentioning "pump" incidentally
        ClassificationResult falsePos1 = classifier.classify(
                "Pump room lighting and exhaust fan arrangement",
                "Civil works shall include pump room lighting and ventilation."
        );
        assertThat(falsePos1.equipmentType()).isNotEqualTo(EquipmentType.PUMP);

        ClassificationResult falsePos2 = classifier.classify(
                "Isolation gate valve on pump suction header",
                "All valves near the pump suction line shall be accessible."
        );
        assertThat(falsePos2.equipmentType()).isEqualTo(EquipmentType.VALVE);
    }

    private void assertPump(String subject, String context, PumpCategory expectedCategory) {
        ClassificationResult result = classifier.classify(subject, context);
        assertThat(result.equipmentType()).isEqualTo(EquipmentType.PUMP);
        assertThat(result.pumpCategory()).isEqualTo(expectedCategory);
    }
}

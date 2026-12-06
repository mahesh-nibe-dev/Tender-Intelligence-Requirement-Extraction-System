package com.analyzertensor.tis.common.enums;

/**
 * Equipment domain classification used to strictly separate pumps from auxiliary equipment.
 */
public enum EquipmentType {
    PUMP,
    VALVE,
    MOTOR_STANDALONE,
    BLOWER,
    COMPRESSOR,
    CRANE_HOIST,
    ELECTRICAL_PANEL,
    INSTRUMENT,
    PIPING_ACCESSORY,
    OTHER_NON_PUMP,
    UNKNOWN
}

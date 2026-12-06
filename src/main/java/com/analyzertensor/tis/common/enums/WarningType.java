package com.analyzertensor.tis.common.enums;

/**
 * Categorized validation warning types for extraction, unit, conflict, and ambiguity checks.
 */
public enum WarningType {
    MISSING_VALUE,
    INVALID_NUMBER,
    UNIT_INCONSISTENCY,
    DUPLICATE_PUMP,
    CONFLICTING_SPECIFICATION,
    CONFLICTING_QUANTITY,
    AMBIGUOUS_ASSOCIATION,
    UNCERTAIN_CLASSIFICATION,
    LOW_CONFIDENCE_EXTRACTION,
    UNREALISTIC_REQUIREMENT,
    MISSING_SOURCE_REFERENCE,
    NO_USABLE_CONTENT
}

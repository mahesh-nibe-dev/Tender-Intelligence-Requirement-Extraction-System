package com.analyzertensor.tis.common.enums;

/**
 * Precedence and conflict resolution state of an {@code ExtractedValue} record.
 */
public enum ResolutionState {
    EFFECTIVE,
    ORIGINAL,
    SUPERSEDED,
    CONFLICTING,
    WITHDRAWN
}

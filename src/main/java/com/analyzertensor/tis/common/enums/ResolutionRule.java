package com.analyzertensor.tis.common.enums;

/**
 * Deterministic rule applied when resolving competing values for a logical requirement.
 */
public enum ResolutionRule {
    SINGLE_SOURCE,
    CORROBORATED_AGREEMENT,
    CORRIGENDUM_SUPERSESSION,
    PRECEDENCE_HIERARCHY,
    EXPLICIT_WITHDRAWAL,
    CLARIFICATION_CONTEXT,
    EQUAL_PRECEDENCE_CONFLICT,
    CONTRADICTORY_AMENDMENT_CONFLICT,
    UNSPECIFIED_NEWER_DOC_CONFLICT,
    AMBIGUOUS_AMENDMENT,
    SUPERSESSION_CYCLE_BLOCKED
}

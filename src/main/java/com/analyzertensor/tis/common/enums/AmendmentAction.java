package com.analyzertensor.tis.common.enums;

/**
 * Semantic action expressed by a corrigendum or amendment item against a tender requirement.
 */
public enum AmendmentAction {
    REPLACES_VALUE,
    MODIFIES_PARAMETER,
    CHANGES_QUANTITY,
    EXTENDS_DEADLINE,
    WITHDRAWS_REQUIREMENT,
    ADDS_REQUIREMENT,
    CLARIFIES_REQUIREMENT,
    CONFLICTS_UNDECLARED
}

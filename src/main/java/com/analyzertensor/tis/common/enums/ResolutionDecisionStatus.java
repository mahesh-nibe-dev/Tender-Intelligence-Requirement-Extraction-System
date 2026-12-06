package com.analyzertensor.tis.common.enums;

/**
 * Resolution status recorded in the audit trail for a logical requirement.
 */
public enum ResolutionDecisionStatus {
    RESOLVED,
    UNCHANGED,
    CONFLICTING,
    WITHDRAWN,
    CLARIFIED,
    AMBIGUOUS
}

package com.analyzertensor.tis.common.enums;

/**
 * Extraction and certainty status of a bid condition or document requirement.
 */
public enum BidConditionStatus {
    EXTRACTED,
    NOT_STATED,
    AMBIGUOUS,
    LOW_CONFIDENCE,
    CONFLICTING,
    REQUIRES_REVIEW,
    WITHDRAWN
}

package com.analyzertensor.tis.common.enums;

/**
 * Comparison operator for numeric, monetary, experience, or duration thresholds.
 */
public enum ComparisonOperator {
    GTE(">="),
    GT(">"),
    LTE("<="),
    LT("<"),
    EQ("="),
    NOT_STATED("NOT_STATED");

    private final String symbol;

    ComparisonOperator(String symbol) {
        this.symbol = symbol;
    }

    public String symbol() {
        return symbol;
    }
}

package com.esof401.txguard.model;

/**
 * Decision bands: 70-100 ALLOW, 40-69 REVIEW, 0-39 BLOCK.
 */
public enum Decision {
    ALLOW,
    REVIEW,
    BLOCK;

    public static Decision fromScore(int trustScore) {
        if (trustScore >= 70) {
            return ALLOW;
        }
        if (trustScore >= 40) {
            return REVIEW;
        }
        return BLOCK;
    }
}

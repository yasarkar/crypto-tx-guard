package com.esof401.txguard.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DecisionTest {

    @Test
    void mapsScoresToReportBands() {
        // 70-100 ALLOW
        assertEquals(Decision.ALLOW, Decision.fromScore(100));
        assertEquals(Decision.ALLOW, Decision.fromScore(70));
        // 40-69 REVIEW
        assertEquals(Decision.REVIEW, Decision.fromScore(69));
        assertEquals(Decision.REVIEW, Decision.fromScore(40));
        // 0-39 BLOCK
        assertEquals(Decision.BLOCK, Decision.fromScore(39));
        assertEquals(Decision.BLOCK, Decision.fromScore(0));
    }
}

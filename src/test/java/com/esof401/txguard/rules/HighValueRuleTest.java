package com.esof401.txguard.rules;

import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.model.RuleFinding;
import com.esof401.txguard.support.TestFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HighValueRuleTest {

    private final HighValueRule rule = new HighValueRule();

    private EvaluationRequest withAmount(String amountUsd) {
        return TestFixtures.request(TestFixtures.address(1), TestFixtures.address(2), amountUsd, null);
    }

    @Test
    void flagsCriticalAbove50000() {
        List<RuleFinding> findings = rule.evaluate(withAmount("50000.01"));

        assertEquals(1, findings.size());
        RuleFinding finding = findings.get(0);
        assertEquals("HighValueRule", finding.ruleName());
        assertEquals("HIGH_VALUE_CRITICAL", finding.signalCode());
        assertEquals(-35, finding.scoreDelta());
        assertFalse(finding.veto());
    }

    @Test
    void flagsHighFromAbove10000UpTo50000() {
        for (String amount : List.of("10000.01", "25000", "50000")) {
            List<RuleFinding> findings = rule.evaluate(withAmount(amount));
            assertEquals(1, findings.size(), amount);
            assertEquals("HIGH_VALUE", findings.get(0).signalCode(), amount);
            assertEquals(-20, findings.get(0).scoreDelta(), amount);
        }
    }

    @Test
    void criticalAndHighAreMutuallyExclusive() {
        List<RuleFinding> findings = rule.evaluate(withAmount("75000"));

        assertEquals(1, findings.size());
        assertEquals("HIGH_VALUE_CRITICAL", findings.get(0).signalCode());
    }

    @Test
    void producesNoFindingAtOrBelow10000() {
        assertTrue(rule.evaluate(withAmount("10000")).isEmpty());
        assertTrue(rule.evaluate(withAmount("0")).isEmpty());
    }

    @Test
    void ignoresNullAndNegativeAmount() {
        EvaluationRequest nullAmount = new EvaluationRequest(
                TestFixtures.address(1), TestFixtures.address(2), "ethereum", "USDC", null, null);
        assertTrue(rule.evaluate(nullAmount).isEmpty());
        assertTrue(rule.evaluate(withAmount("-1")).isEmpty());
    }
}

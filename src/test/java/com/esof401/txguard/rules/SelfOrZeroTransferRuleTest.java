package com.esof401.txguard.rules;

import com.esof401.txguard.model.RuleFinding;
import com.esof401.txguard.support.TestFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SelfOrZeroTransferRuleTest {

    private final SelfOrZeroTransferRule rule = new SelfOrZeroTransferRule();

    @Test
    void flagsSelfTransfer() {
        String sameAddress = TestFixtures.address(1);
        List<RuleFinding> findings = rule.evaluate(
                TestFixtures.request(sameAddress, sameAddress, "100", null));

        assertEquals(1, findings.size());
        RuleFinding finding = findings.get(0);
        assertEquals("SelfOrZeroTransferRule", finding.ruleName());
        assertEquals("SELF_OR_ZERO_TRANSFER", finding.signalCode());
        assertEquals(-25, finding.scoreDelta());
        assertFalse(finding.veto());
    }

    @Test
    void flagsSelfTransferAcrossCaseAndSpaces() {
        String upper = "  " + TestFixtures.address(1).toUpperCase(Locale.ROOT) + "  ";
        List<RuleFinding> findings = rule.evaluate(
                TestFixtures.request(upper, TestFixtures.address(1), "100", null));

        assertEquals(1, findings.size());
        assertEquals("SELF_OR_ZERO_TRANSFER", findings.get(0).signalCode());
    }

    @Test
    void flagsTransferToZeroAddress() {
        List<RuleFinding> findings = rule.evaluate(
                TestFixtures.request(TestFixtures.address(1), TestFixtures.ZERO_ADDRESS, "100", null));

        assertEquals(1, findings.size());
        assertEquals("SELF_OR_ZERO_TRANSFER", findings.get(0).signalCode());
        assertEquals(-25, findings.get(0).scoreDelta());
    }

    @Test
    void normalTransferProducesNoFinding() {
        assertTrue(rule.evaluate(
                TestFixtures.request(TestFixtures.address(1), TestFixtures.address(2), "100", null)).isEmpty());
    }

    @Test
    void invalidTargetProducesNoFinding() {
        assertTrue(rule.evaluate(
                TestFixtures.request(TestFixtures.address(1), "0x123", "100", null)).isEmpty());
    }
}

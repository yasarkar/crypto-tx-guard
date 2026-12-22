package com.esof401.txguard.rules;

import com.esof401.txguard.model.RuleFinding;
import com.esof401.txguard.support.TestFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlacklistRuleTest {

    private final BlacklistRule rule = new BlacklistRule(TestFixtures.threatIntelStore());

    @Test
    void vetoesBlacklistedTarget() {
        List<RuleFinding> findings = rule.evaluate(
                TestFixtures.request(TestFixtures.address(1), TestFixtures.BLACKLISTED_TARGET, "100", null));

        assertEquals(1, findings.size());
        RuleFinding finding = findings.get(0);
        assertEquals("BlacklistRule", finding.ruleName());
        assertEquals("BLACKLISTED_DESTINATION", finding.signalCode());
        assertEquals(0, finding.scoreDelta());
        assertTrue(finding.veto());
        assertTrue(finding.reason().contains("Known Wallet Drainer (Local Threat Intel)"));
    }

    @Test
    void vetoesBlacklistedTargetInMixedCaseAndWithSpaces() {
        String mixedCase = "  " + TestFixtures.BLACKLISTED_TARGET.toUpperCase(Locale.ROOT) + "  ";
        List<RuleFinding> findings = rule.evaluate(
                TestFixtures.request(TestFixtures.address(1), mixedCase, "100", null));

        assertEquals(1, findings.size());
        assertTrue(findings.get(0).veto());
    }

    @Test
    void ignoresNonBlacklistedTarget() {
        assertTrue(rule.evaluate(
                TestFixtures.request(TestFixtures.address(1), TestFixtures.address(2), "100", null)).isEmpty());
    }

    @Test
    void ignoresInvalidTarget() {
        assertTrue(rule.evaluate(
                TestFixtures.request(TestFixtures.address(1), "0x1234", "100", null)).isEmpty());
    }
}

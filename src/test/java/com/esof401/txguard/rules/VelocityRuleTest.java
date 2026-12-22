package com.esof401.txguard.rules;

import com.esof401.txguard.model.RuleFinding;
import com.esof401.txguard.service.VelocityTracker;
import com.esof401.txguard.support.TestFixtures;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VelocityRuleTest {

    private static final String TARGET = TestFixtures.address(2);

    private VelocityRule newRule() {
        return new VelocityRule(new VelocityTracker(60), 5);
    }

    @Test
    void fifthAttemptWithinWindowIsFlagged() {
        VelocityRule rule = newRule();
        String from = TestFixtures.address(100);

        for (int attempt = 1; attempt <= 4; attempt++) {
            assertTrue(rule.evaluate(TestFixtures.request(from, TARGET, "100", null)).isEmpty(),
                    "attempt " + attempt);
        }

        List<RuleFinding> findings = rule.evaluate(TestFixtures.request(from, TARGET, "100", null));
        assertEquals(1, findings.size());
        RuleFinding finding = findings.get(0);
        assertEquals("VelocityRule", finding.ruleName());
        assertEquals("VELOCITY_ANOMALY", finding.signalCode());
        assertEquals(-35, finding.scoreDelta());
        assertFalse(finding.veto());
        assertFalse(finding.reason().isBlank());

        assertFalse(rule.evaluate(TestFixtures.request(from, TARGET, "100", null)).isEmpty());
    }

    @Test
    void differentSendersHaveSeparateWindows() {
        VelocityRule rule = newRule();
        String senderA = TestFixtures.address(101);
        String senderB = TestFixtures.address(102);

        for (int attempt = 1; attempt <= 4; attempt++) {
            assertTrue(rule.evaluate(TestFixtures.request(senderA, TARGET, "100", null)).isEmpty());
        }
        assertTrue(rule.evaluate(TestFixtures.request(senderB, TARGET, "100", null)).isEmpty());
        assertFalse(rule.evaluate(TestFixtures.request(senderA, TARGET, "100", null)).isEmpty());
    }

    @Test
    void senderAddressIsNormalizedBeforeCounting() {
        VelocityRule rule = newRule();
        String lower = TestFixtures.address(103);
        String upper = lower.toUpperCase(Locale.ROOT);

        for (int attempt = 1; attempt <= 4; attempt++) {
            String from = attempt % 2 == 0 ? upper : lower;
            assertTrue(rule.evaluate(TestFixtures.request(from, TARGET, "100", null)).isEmpty());
        }
        assertFalse(rule.evaluate(TestFixtures.request(upper, TARGET, "100", null)).isEmpty());
    }

    @Test
    void invalidSenderIsIgnored() {
        VelocityRule rule = newRule();

        for (int attempt = 1; attempt <= 6; attempt++) {
            assertTrue(rule.evaluate(TestFixtures.request("0x1234", TARGET, "100", null)).isEmpty());
        }
    }

    @Test
    void trackerKeepsBoundaryTimestampAndPrunesExpiredOnes() {
        VelocityTracker tracker = new VelocityTracker(60);
        String address = "0xabc";
        Instant start = Instant.parse("2026-12-22T10:00:00Z");

        assertEquals(1, tracker.record(address, start));
        // Exactly 60 seconds later: the first attempt is still inside the window.
        assertEquals(2, tracker.record(address, start.plusSeconds(60)));
        // 61 seconds after the first record: the oldest attempt is pruned.
        assertEquals(2, tracker.record(address, start.plusSeconds(61)));
    }
}

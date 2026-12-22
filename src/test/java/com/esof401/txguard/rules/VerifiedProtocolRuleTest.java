package com.esof401.txguard.rules;

import com.esof401.txguard.model.RuleFinding;
import com.esof401.txguard.service.ThreatIntelStore;
import com.esof401.txguard.support.TestFixtures;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VerifiedProtocolRuleTest {

    private final ThreatIntelStore store = TestFixtures.threatIntelStore();
    private final VerifiedProtocolRule rule = new VerifiedProtocolRule(store);

    @Test
    void givesBonusForVerifiedProtocol() {
        List<RuleFinding> findings = rule.evaluate(
                TestFixtures.request(TestFixtures.address(1), TestFixtures.VERIFIED_TARGET, "100", null));

        assertEquals(1, findings.size());
        RuleFinding finding = findings.get(0);
        assertEquals("VerifiedProtocolRule", finding.ruleName());
        assertEquals("VERIFIED_PROTOCOL", finding.signalCode());
        assertEquals(15, finding.scoreDelta());
        assertFalse(finding.veto());
    }

    @Test
    void normalizesMixedCaseTarget() {
        String mixedCase = TestFixtures.VERIFIED_TARGET.toUpperCase(Locale.ROOT);
        List<RuleFinding> findings = rule.evaluate(
                TestFixtures.request(TestFixtures.address(1), mixedCase, "100", null));

        assertEquals(1, findings.size());
        assertEquals("VERIFIED_PROTOCOL", findings.get(0).signalCode());
    }

    @Test
    void ignoresUnknownTarget() {
        assertTrue(rule.evaluate(
                TestFixtures.request(TestFixtures.address(1), TestFixtures.address(2), "100", null)).isEmpty());
    }

    @Test
    void ignoresInvalidTarget() {
        assertTrue(rule.evaluate(
                TestFixtures.request(TestFixtures.address(1), "0x1234", "100", null)).isEmpty());
    }

    @Test
    void givesNoBonusWhenTargetIsAlsoBlacklisted() {
        String address = "0x" + "a".repeat(40);
        String json = """
                {
                  "blacklist": [{"address": "%s", "label": "bad"}],
                  "verifiedProtocols": [{"address": "%s", "label": "good"}]
                }
                """.formatted(address, address);
        ThreatIntelStore overlappingStore = new ThreatIntelStore(
                new ObjectMapper(),
                new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8)),
                new SimpleMeterRegistry());
        VerifiedProtocolRule overlapRule = new VerifiedProtocolRule(overlappingStore);

        assertTrue(overlapRule.evaluate(
                TestFixtures.request(TestFixtures.address(1), address, "100", null)).isEmpty());
    }
}

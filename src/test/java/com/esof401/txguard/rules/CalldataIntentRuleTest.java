package com.esof401.txguard.rules;

import com.esof401.txguard.model.RuleFinding;
import com.esof401.txguard.support.TestFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalldataIntentRuleTest {

    private final CalldataIntentRule rule = new CalldataIntentRule();

    private List<RuleFinding> evaluateWithCalldata(String calldata) {
        return rule.evaluate(TestFixtures.request(TestFixtures.address(1), TestFixtures.address(2), "100", calldata));
    }

    @Test
    void flagsUnlimitedApprove() {
        List<RuleFinding> findings = evaluateWithCalldata(TestFixtures.APPROVE_MAX_UINT_CALLDATA);

        assertEquals(1, findings.size());
        RuleFinding finding = findings.get(0);
        assertEquals("CalldataIntentRule", finding.ruleName());
        assertEquals("UNLIMITED_ERC20_APPROVAL", finding.signalCode());
        assertEquals(-40, finding.scoreDelta());
        assertFalse(finding.veto());
    }

    @Test
    void acceptsUppercaseCalldata() {
        List<RuleFinding> findings = evaluateWithCalldata(
                TestFixtures.APPROVE_MAX_UINT_CALLDATA.toUpperCase(Locale.ROOT));

        assertEquals(1, findings.size());
        assertEquals("UNLIMITED_ERC20_APPROVAL", findings.get(0).signalCode());
    }

    @Test
    void ignoresLimitedApprove() {
        assertTrue(evaluateWithCalldata(TestFixtures.LIMITED_APPROVE_CALLDATA).isEmpty());
    }

    @Test
    void flagsFullNftApproval() {
        List<RuleFinding> findings = evaluateWithCalldata(TestFixtures.SET_APPROVAL_FOR_ALL_TRUE_CALLDATA);

        assertEquals(1, findings.size());
        RuleFinding finding = findings.get(0);
        assertEquals("CalldataIntentRule", finding.ruleName());
        assertEquals("NFT_FULL_APPROVAL", finding.signalCode());
        assertEquals(-50, finding.scoreDelta());
        assertFalse(finding.veto());
    }

    @Test
    void ignoresRevokedNftApproval() {
        assertTrue(evaluateWithCalldata(TestFixtures.SET_APPROVAL_FOR_ALL_FALSE_CALLDATA).isEmpty());
    }

    @Test
    void ignoresPlainTransfer() {
        assertTrue(evaluateWithCalldata(TestFixtures.TRANSFER_CALLDATA).isEmpty());
    }

    @Test
    void ignoresUnknownSelector() {
        assertTrue(evaluateWithCalldata(TestFixtures.UNKNOWN_SELECTOR_CALLDATA).isEmpty());
    }

    @Test
    void ignoresMissingCalldata() {
        assertTrue(evaluateWithCalldata(null).isEmpty());
        assertTrue(evaluateWithCalldata("").isEmpty());
        assertTrue(evaluateWithCalldata("   ").isEmpty());
    }

    @Test
    void ignoresTruncatedAndMalformedCalldata() {
        List<String> malformed = List.of(
                "0x",
                "0x12",
                "0xzzzzzzzz",
                "0x095ea7b3abc",
                "0x095ea7b3" + "0".repeat(64),
                "0x095ea7b3" + "g".repeat(128));
        for (String calldata : malformed) {
            assertTrue(evaluateWithCalldata(calldata).isEmpty(), calldata);
        }
    }
}

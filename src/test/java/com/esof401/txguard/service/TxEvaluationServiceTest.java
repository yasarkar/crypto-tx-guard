package com.esof401.txguard.service;

import com.esof401.txguard.model.Decision;
import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.model.EvaluationResponse;
import com.esof401.txguard.rules.BlacklistRule;
import com.esof401.txguard.rules.CalldataIntentRule;
import com.esof401.txguard.rules.HighValueRule;
import com.esof401.txguard.rules.RiskRule;
import com.esof401.txguard.rules.SelfOrZeroTransferRule;
import com.esof401.txguard.rules.VelocityRule;
import com.esof401.txguard.rules.VerifiedProtocolRule;
import com.esof401.txguard.support.TestFixtures;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TxEvaluationServiceTest {

    private static final String EXAMPLE_FROM = "0x71C7656EC7ab88b098defB751B7401B5f6d8976F";

    private SimpleMeterRegistry meterRegistry;
    private TxEvaluationService service;

    @BeforeEach
    void setUp() {
        ThreatIntelStore store = TestFixtures.threatIntelStore();
        meterRegistry = new SimpleMeterRegistry();
        List<RiskRule> rules = List.of(
                new VerifiedProtocolRule(store),
                new VelocityRule(new VelocityTracker(60), 5),
                new SelfOrZeroTransferRule(),
                new HighValueRule(),
                new CalldataIntentRule(),
                new BlacklistRule(store));
        service = new TxEvaluationService(rules, store, meterRegistry);
    }

    private EvaluationResponse evaluate(String from, String to, String amountUsd, String calldata) {
        return service.evaluate(TestFixtures.request(from, to, amountUsd, calldata));
    }

    private EvaluationResponse evaluateExample() {
        return service.evaluate(new EvaluationRequest(
                EXAMPLE_FROM,
                TestFixtures.BLACKLISTED_TARGET,
                "ethereum",
                "USDC",
                new BigDecimal("25000"),
                TestFixtures.APPROVE_MAX_UINT_CALLDATA));
    }

    // --- scoring, veto and decision bands ---

    @Test
    void cleanTransactionIsAllowedWithFullScore() {
        EvaluationResponse response = evaluate(TestFixtures.address(1), TestFixtures.address(2), "100", null);

        assertEquals(Decision.ALLOW, response.decision());
        assertEquals(100, response.trustScore());
        assertTrue(response.triggeredRules().isEmpty());
        assertEquals("NATIVE_TRANSFER", response.detectedIntent());
        assertNull(response.addressLabel());
        assertEquals("Clean transaction: no risk findings.", response.recommendation());
        assertTrue(response.evaluationId().matches("txg-[0-9a-f]{8}"));
        assertNotNull(response.evaluatedAt());
        assertEquals(0, response.evaluatedAt().getNano());
    }

    @Test
    void reportExampleIsBlockedByVeto() {
        EvaluationResponse response = evaluateExample();

        assertEquals(Decision.BLOCK, response.decision());
        assertEquals(0, response.trustScore());
        assertEquals("UNLIMITED_ERC20_APPROVE", response.detectedIntent());
        assertEquals("Known Wallet Drainer (Local Threat Intel)", response.addressLabel());
        assertEquals(List.of("BLACKLISTED_DESTINATION", "UNLIMITED_ERC20_APPROVAL", "HIGH_VALUE"),
                response.triggeredRules());
        assertEquals("Transaction blocked: the destination address is on the known phishing/drainer blacklist.",
                response.recommendation());
        assertEquals(1.0, meterRegistry.get("txguard.evaluations")
                .tag("decision", "BLOCK")
                .tag("chain", "ethereum")
                .counter().count());
    }

    @Test
    void highValueAloneIsAllowedWith80() {
        EvaluationResponse response = evaluate(TestFixtures.address(10), TestFixtures.address(11), "15000", null);

        assertEquals(Decision.ALLOW, response.decision());
        assertEquals(80, response.trustScore());
        assertEquals(List.of("HIGH_VALUE"), response.triggeredRules());
    }

    @Test
    void selfTransferAloneIsAllowedWith75() {
        EvaluationResponse response = evaluate(TestFixtures.address(12), TestFixtures.address(12), "100", null);

        assertEquals(Decision.ALLOW, response.decision());
        assertEquals(75, response.trustScore());
        assertEquals(List.of("SELF_OR_ZERO_TRANSFER"), response.triggeredRules());
    }

    @Test
    void zeroAddressTransferAloneIsAllowedWith75() {
        EvaluationResponse response = evaluate(
                TestFixtures.address(13), TestFixtures.ZERO_ADDRESS, "100", null);

        assertEquals(Decision.ALLOW, response.decision());
        assertEquals(75, response.trustScore());
        assertEquals(List.of("SELF_OR_ZERO_TRANSFER"), response.triggeredRules());
    }

    @Test
    void verifiedProtocolBonusOffsetsHighValue() {
        EvaluationResponse response = evaluate(
                TestFixtures.address(14), TestFixtures.VERIFIED_TARGET, "15000", null);

        assertEquals(Decision.ALLOW, response.decision());
        assertEquals(95, response.trustScore());
        assertEquals(List.of("HIGH_VALUE", "VERIFIED_PROTOCOL"), response.triggeredRules());
        assertEquals("Uniswap V3 SwapRouter", response.addressLabel());
    }

    @Test
    void verifiedProtocolBonusIsCappedAt100() {
        EvaluationResponse response = evaluate(
                TestFixtures.address(15), TestFixtures.VERIFIED_TARGET, "100", null);

        assertEquals(Decision.ALLOW, response.decision());
        assertEquals(100, response.trustScore());
        assertEquals(List.of("VERIFIED_PROTOCOL"), response.triggeredRules());
    }

    @Test
    void highValueCriticalAloneIsReviewWith65() {
        EvaluationResponse response = evaluate(TestFixtures.address(16), TestFixtures.address(17), "50000.01", null);

        assertEquals(Decision.REVIEW, response.decision());
        assertEquals(65, response.trustScore());
        assertEquals(List.of("HIGH_VALUE_CRITICAL"), response.triggeredRules());
    }

    @Test
    void thresholdsAtExactly50000And10000() {
        EvaluationResponse fiftyThousand = evaluate(TestFixtures.address(18), TestFixtures.address(19), "50000", null);
        assertEquals(Decision.ALLOW, fiftyThousand.decision());
        assertEquals(80, fiftyThousand.trustScore());
        assertEquals(List.of("HIGH_VALUE"), fiftyThousand.triggeredRules());

        EvaluationResponse tenThousand = evaluate(TestFixtures.address(20), TestFixtures.address(21), "10000", null);
        assertEquals(100, tenThousand.trustScore());
        assertTrue(tenThousand.triggeredRules().isEmpty());
    }

    @Test
    void unlimitedApprovalAloneIsReviewWith60() {
        EvaluationResponse response = evaluate(TestFixtures.address(22), TestFixtures.address(23), "100",
                TestFixtures.APPROVE_MAX_UINT_CALLDATA);

        assertEquals(Decision.REVIEW, response.decision());
        assertEquals(60, response.trustScore());
        assertEquals(List.of("UNLIMITED_ERC20_APPROVAL"), response.triggeredRules());
        assertEquals("UNLIMITED_ERC20_APPROVE", response.detectedIntent());
    }

    @Test
    void nftFullApprovalAloneIsReviewWith50() {
        EvaluationResponse response = evaluate(TestFixtures.address(24), TestFixtures.address(25), "100",
                TestFixtures.SET_APPROVAL_FOR_ALL_TRUE_CALLDATA);

        assertEquals(Decision.REVIEW, response.decision());
        assertEquals(50, response.trustScore());
        assertEquals(List.of("NFT_FULL_APPROVAL"), response.triggeredRules());
    }

    @Test
    void velocityFifthAttemptIsReviewWith65() {
        String from = TestFixtures.address(26);
        String to = TestFixtures.address(27);

        for (int attempt = 1; attempt <= 4; attempt++) {
            EvaluationResponse response = evaluate(from, to, "100", null);
            assertEquals(Decision.ALLOW, response.decision(), "attempt " + attempt);
            assertEquals(100, response.trustScore(), "attempt " + attempt);
        }

        EvaluationResponse fifth = evaluate(from, to, "100", null);
        assertEquals(Decision.REVIEW, fifth.decision());
        assertEquals(65, fifth.trustScore());
        assertEquals(List.of("VELOCITY_ANOMALY"), fifth.triggeredRules());
    }

    @Test
    void nftFullApprovalAndHighValueBlock() {
        EvaluationResponse response = evaluate(TestFixtures.address(28), TestFixtures.address(29), "15000",
                TestFixtures.SET_APPROVAL_FOR_ALL_TRUE_CALLDATA);

        assertEquals(Decision.BLOCK, response.decision());
        assertEquals(30, response.trustScore());
        assertEquals(List.of("NFT_FULL_APPROVAL", "HIGH_VALUE"), response.triggeredRules());
    }

    @Test
    void unlimitedApprovalAndVelocityBlock() {
        String from = TestFixtures.address(30);
        String to = TestFixtures.address(31);
        EvaluationResponse last = null;

        for (int attempt = 1; attempt <= 5; attempt++) {
            last = evaluate(from, to, "100", TestFixtures.APPROVE_MAX_UINT_CALLDATA);
        }

        assertNotNull(last);
        assertEquals(Decision.BLOCK, last.decision());
        assertEquals(25, last.trustScore());
        assertEquals(List.of("UNLIMITED_ERC20_APPROVAL", "VELOCITY_ANOMALY"), last.triggeredRules());
    }

    @Test
    void scoreIsClampedAtZero() {
        String from = TestFixtures.address(32);
        String to = TestFixtures.address(33);
        EvaluationResponse last = null;

        for (int attempt = 1; attempt <= 5; attempt++) {
            last = evaluate(from, to, "60000", TestFixtures.SET_APPROVAL_FOR_ALL_TRUE_CALLDATA);
        }

        // 100 - 50 - 35 - 35 = -20 -> clamped to 0
        assertNotNull(last);
        assertEquals(Decision.BLOCK, last.decision());
        assertEquals(0, last.trustScore());
        assertEquals(List.of("NFT_FULL_APPROVAL", "HIGH_VALUE_CRITICAL", "VELOCITY_ANOMALY"),
                last.triggeredRules());
    }

    // --- address normalization inside the service ---

    @Test
    void blacklistedTargetIsBlockedInMixedCase() {
        String mixedCase = TestFixtures.BLACKLISTED_TARGET.toUpperCase(Locale.ROOT);
        EvaluationResponse response = evaluate(TestFixtures.address(34), mixedCase, "100", null);

        assertEquals(Decision.BLOCK, response.decision());
        assertEquals(0, response.trustScore());
        assertEquals(List.of("BLACKLISTED_DESTINATION"), response.triggeredRules());
        assertEquals("Known Wallet Drainer (Local Threat Intel)", response.addressLabel());
    }

    @Test
    void addressNormalizationDetectsSelfTransferAcrossCase() {
        String mixed = "0x" + "AbCdEf" + "0".repeat(33) + "1";
        String lower = mixed.toLowerCase(Locale.ROOT);

        EvaluationResponse response = evaluate("  " + mixed + "  ", lower, "100", null);

        assertEquals(Decision.ALLOW, response.decision());
        assertEquals(75, response.trustScore());
        assertEquals(List.of("SELF_OR_ZERO_TRANSFER"), response.triggeredRules());
    }

    @Test
    void chainIsNormalizedToLowercase() {
        EvaluationResponse response = service.evaluate(new EvaluationRequest(
                TestFixtures.address(35), TestFixtures.address(36), " BASE ", "USDC", new BigDecimal("100"), null));

        assertEquals(Decision.ALLOW, response.decision());
        assertEquals(100, response.trustScore());
    }

    @Test
    void detectedIntentComesFromCalldata() {
        String to = TestFixtures.NORMAL_TARGET;

        assertEquals("ERC20_APPROVE",
                evaluate(TestFixtures.nextAddress(), to, "100", TestFixtures.LIMITED_APPROVE_CALLDATA).detectedIntent());
        assertEquals("UNLIMITED_ERC20_APPROVE",
                evaluate(TestFixtures.nextAddress(), to, "100", TestFixtures.APPROVE_MAX_UINT_CALLDATA).detectedIntent());
        assertEquals("NFT_SET_APPROVAL_FOR_ALL",
                evaluate(TestFixtures.nextAddress(), to, "100", TestFixtures.SET_APPROVAL_FOR_ALL_TRUE_CALLDATA).detectedIntent());
        assertEquals("ERC20_TRANSFER",
                evaluate(TestFixtures.nextAddress(), to, "100", TestFixtures.TRANSFER_CALLDATA).detectedIntent());
        assertEquals("UNKNOWN_CONTRACT_CALL",
                evaluate(TestFixtures.nextAddress(), to, "100", TestFixtures.UNKNOWN_SELECTOR_CALLDATA).detectedIntent());
        assertEquals("UNKNOWN",
                evaluate(TestFixtures.nextAddress(), to, "100", "0xzzzz").detectedIntent());
        assertEquals("UNKNOWN",
                evaluate(TestFixtures.nextAddress(), to, "100", "0x095ea7b3").detectedIntent());
        assertEquals("UNKNOWN",
                evaluate(TestFixtures.nextAddress(), to, "100", "0xa22cb465").detectedIntent());
        assertEquals("UNKNOWN",
                evaluate(TestFixtures.nextAddress(), to, "100", "0xa9059cbb").detectedIntent());
        assertEquals("NATIVE_TRANSFER",
                evaluate(TestFixtures.nextAddress(), to, "100", "   ").detectedIntent());
    }

    // --- validation layer ---

    @Test
    void invalidFromAddressIsRejected() {
        InvalidRequestException ex = assertThrows(InvalidRequestException.class,
                () -> evaluate("0x1234", TestFixtures.address(39), "100", null));
        assertTrue(ex.getMessage().startsWith("fromAddress:"));
    }

    @Test
    void invalidToAddressIsRejected() {
        InvalidRequestException ex = assertThrows(InvalidRequestException.class,
                () -> evaluate(TestFixtures.address(40), "not-an-address", "100", null));
        assertTrue(ex.getMessage().startsWith("toAddress:"));
    }

    @Test
    void unsupportedChainIsRejected() {
        InvalidRequestException ex = assertThrows(InvalidRequestException.class,
                () -> service.evaluate(new EvaluationRequest(
                        TestFixtures.address(41), TestFixtures.address(42), "solana", "USDC",
                        new BigDecimal("100"), null)));
        assertTrue(ex.getMessage().contains("solana"));
        assertTrue(ex.getMessage().contains("ethereum"));
    }

    @Test
    void negativeAmountIsRejected() {
        InvalidRequestException ex = assertThrows(InvalidRequestException.class,
                () -> evaluate(TestFixtures.address(43), TestFixtures.address(44), "-1", null));
        assertEquals("amountUsd: must not be negative", ex.getMessage());
    }

    @Test
    void nullAmountIsRejected() {
        InvalidRequestException ex = assertThrows(InvalidRequestException.class,
                () -> service.evaluate(new EvaluationRequest(
                        TestFixtures.address(45), TestFixtures.address(46), "ethereum", "USDC", null, null)));
        assertEquals("amountUsd: required field", ex.getMessage());
    }

    @Test
    void nullRequestIsRejected() {
        assertThrows(InvalidRequestException.class, () -> service.evaluate(null));
    }

    @Test
    void rejectedRequestsDoNotCountTowardVelocityWindow() {
        String from = TestFixtures.address(47);
        String to = TestFixtures.address(48);

        for (int attempt = 0; attempt < 6; attempt++) {
            assertThrows(InvalidRequestException.class, () -> service.evaluate(new EvaluationRequest(
                    from, to, "solana", "USDC", new BigDecimal("100"), null)));
        }

        EvaluationResponse response = evaluate(from, to, "100", null);
        assertEquals(Decision.ALLOW, response.decision());
        assertEquals(100, response.trustScore());
        assertTrue(response.triggeredRules().isEmpty());
    }

    @Test
    void velocityTrackerEvictsExpiredSenders() {
        VelocityTracker tracker = new VelocityTracker(60);
        Instant start = Instant.parse("2026-12-22T10:00:00Z");

        assertEquals(1, tracker.record("0xaaa", start));
        assertEquals(1, tracker.trackedSenderCount());

        // 61 seconds later the first sender has no attempts left inside the window.
        assertEquals(1, tracker.record("0xbbb", start.plusSeconds(61)));
        assertEquals(1, tracker.trackedSenderCount());
    }
}

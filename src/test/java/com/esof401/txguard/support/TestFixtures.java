package com.esof401.txguard.support;

import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.service.ThreatIntelStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.core.io.ClassPathResource;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared test data. Uses the real threat-intel.json from the classpath.
 */
public final class TestFixtures {

    public static final String BLACKLISTED_TARGET = "0xdead00000000000000000000000000000000beef";
    public static final String VERIFIED_TARGET = "0xe592427a0aece92de3edee1f18e0157c05861564";
    public static final String ZERO_ADDRESS = "0x" + "0".repeat(40);
    public static final String NORMAL_TARGET = "0x" + "9".repeat(40);

    public static final String APPROVE_MAX_UINT_CALLDATA =
            "0x095ea7b3" + "0".repeat(24) + "deadbeef" + "0".repeat(32) + "f".repeat(64);
    public static final String LIMITED_APPROVE_CALLDATA =
            "0x095ea7b3" + "0".repeat(24) + "deadbeef" + "0".repeat(32) + "0".repeat(63) + "1";
    public static final String SET_APPROVAL_FOR_ALL_TRUE_CALLDATA =
            "0xa22cb465" + "0".repeat(64) + "0".repeat(63) + "1";
    public static final String SET_APPROVAL_FOR_ALL_FALSE_CALLDATA =
            "0xa22cb465" + "0".repeat(64) + "0".repeat(64);
    public static final String TRANSFER_CALLDATA = "0xa9059cbb" + "0".repeat(128);
    public static final String UNKNOWN_SELECTOR_CALLDATA = "0x12345678" + "0".repeat(128);

    private static final AtomicLong SEQUENCE = new AtomicLong(1_000_000);

    private TestFixtures() {
    }

    public static ThreatIntelStore threatIntelStore() {
        return new ThreatIntelStore(
                new ObjectMapper(),
                new ClassPathResource("threat-intel.json"),
                new SimpleMeterRegistry());
    }

    /**
     * Builds a valid 40-hex-character address from a seed number.
     * Seeds must be greater than zero so the zero address is never produced.
     */
    public static String address(long seed) {
        return "0x" + String.format("%040x", seed);
    }

    /**
     * Returns a new valid address on every call.
     * Tests that do not need a specific sender use this to avoid shared state
     * (for example the velocity window) between tests.
     */
    public static String nextAddress() {
        return address(SEQUENCE.incrementAndGet());
    }

    public static EvaluationRequest request(String from, String to, String amountUsd, String calldata) {
        return new EvaluationRequest(from, to, "ethereum", "USDC", new BigDecimal(amountUsd), calldata);
    }
}

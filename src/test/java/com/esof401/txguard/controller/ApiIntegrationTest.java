package com.esof401.txguard.controller;

import com.esof401.txguard.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ApiIntegrationTest {

    /** Mixed-case form of TestFixtures.VERIFIED_TARGET: proves normalization through HTTP. */
    private static final String VERIFIED_MIXED_CASE = "0xE592427A0AEce92De3Edee1F18E0157C05861564";

    private static final String WATCHLIST_UPPER = "0x" + "A".repeat(40);
    private static final String WATCHLIST_LOWER = "0x" + "a".repeat(40);

    @Autowired
    private MockMvc mockMvc;

    private static String evaluateBody(String from, String to, String amountUsd, String calldata) {
        String calldataField = calldata == null ? "" : ", \"calldata\": \"" + calldata + "\"";
        return """
                {"fromAddress": "%s", "toAddress": "%s", "chain": "ethereum", "token": "USDC", "amountUsd": %s%s}
                """.formatted(from, to, amountUsd, calldataField);
    }

    private static String watchlistBody(String address, String label) {
        String labelField = label == null ? "" : ", \"label\": \"" + label + "\"";
        return """
                {"address": "%s"%s}
                """.formatted(address, labelField);
    }

    // --- GET /health ---

    @Test
    void healthEndpointReturnsStatusAndRuleCount() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("crypto-tx-guard"))
                .andExpect(jsonPath("$.activeRuleCount").value(6))
                .andExpect(jsonPath("$.studentId").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    // --- GET /metrics ---

    @Test
    void metricsEndpointReturnsPrometheusText() throws Exception {
        mockMvc.perform(get("/metrics"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andExpect(content().string(containsString("# HELP")))
                .andExpect(content().string(containsString("txguard_watchlist_size")))
                .andExpect(content().string(containsString("http_server_requests_seconds_bucket")));
    }

    // --- POST /api/tx/evaluate ---

    @Test
    void evaluateReportExampleReturnsBlock() throws Exception {
        // Exact request payload from the report (section 2.1).
        String body = """
                {"fromAddress":"0x71C7656EC7ab88b098defB751B7401B5f6d8976F","toAddress":"0xdead00000000000000000000000000000000beef","chain":"ethereum","token":"USDC","amountUsd":25000,"calldata":"0x095ea7b3000000000000000000000000deadbeef00000000000000000000000000000000ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"}
                """;

        mockMvc.perform(post("/api/tx/evaluate").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.evaluationId", matchesPattern("txg-[0-9a-f]{8}")))
                .andExpect(jsonPath("$.decision").value("BLOCK"))
                .andExpect(jsonPath("$.trustScore").value(0))
                .andExpect(jsonPath("$.detectedIntent").value("UNLIMITED_ERC20_APPROVE"))
                .andExpect(jsonPath("$.addressLabel").value("Known Wallet Drainer (Local Threat Intel)"))
                .andExpect(jsonPath("$.triggeredRules", hasSize(3)))
                .andExpect(jsonPath("$.triggeredRules[0]").value("BLACKLISTED_DESTINATION"))
                .andExpect(jsonPath("$.triggeredRules[1]").value("UNLIMITED_ERC20_APPROVAL"))
                .andExpect(jsonPath("$.triggeredRules[2]").value("HIGH_VALUE"))
                .andExpect(jsonPath("$.recommendation")
                        .value("Transaction blocked: the destination address is on the known phishing/drainer blacklist."))
                .andExpect(jsonPath("$.evaluatedAt").isNotEmpty());
    }

    @Test
    void evaluateCleanTransactionIsAllowed() throws Exception {
        mockMvc.perform(post("/api/tx/evaluate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evaluateBody(TestFixtures.nextAddress(), TestFixtures.NORMAL_TARGET, "100", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("ALLOW"))
                .andExpect(jsonPath("$.trustScore").value(100))
                .andExpect(jsonPath("$.detectedIntent").value("NATIVE_TRANSFER"))
                .andExpect(jsonPath("$.triggeredRules", hasSize(0)))
                .andExpect(jsonPath("$.addressLabel").doesNotExist())
                .andExpect(jsonPath("$.recommendation").value("Clean transaction: no risk findings."));
    }

    @Test
    void evaluateNormalizesMixedCaseVerifiedProtocol() throws Exception {
        mockMvc.perform(post("/api/tx/evaluate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evaluateBody(TestFixtures.nextAddress(), VERIFIED_MIXED_CASE, "15000", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("ALLOW"))
                .andExpect(jsonPath("$.trustScore").value(95))
                .andExpect(jsonPath("$.addressLabel").value("Uniswap V3 SwapRouter"))
                .andExpect(jsonPath("$.triggeredRules", contains("HIGH_VALUE", "VERIFIED_PROTOCOL")));
    }

    @Test
    void evaluateUnlimitedApprovalIsReview() throws Exception {
        mockMvc.perform(post("/api/tx/evaluate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evaluateBody(TestFixtures.nextAddress(), TestFixtures.NORMAL_TARGET, "100",
                                TestFixtures.APPROVE_MAX_UINT_CALLDATA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("REVIEW"))
                .andExpect(jsonPath("$.trustScore").value(60))
                .andExpect(jsonPath("$.detectedIntent").value("UNLIMITED_ERC20_APPROVE"))
                .andExpect(jsonPath("$.triggeredRules", contains("UNLIMITED_ERC20_APPROVAL")));
    }

    @Test
    void evaluateFifthAttemptWithinWindowIsReview() throws Exception {
        String body = evaluateBody(TestFixtures.nextAddress(), TestFixtures.NORMAL_TARGET, "100", null);

        for (int attempt = 1; attempt <= 4; attempt++) {
            mockMvc.perform(post("/api/tx/evaluate").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.decision").value("ALLOW"))
                    .andExpect(jsonPath("$.trustScore").value(100));
        }

        mockMvc.perform(post("/api/tx/evaluate").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("REVIEW"))
                .andExpect(jsonPath("$.trustScore").value(65))
                .andExpect(jsonPath("$.triggeredRules", contains("VELOCITY_ANOMALY")));
    }

    @Test
    void evaluateRejectsInvalidAddress() throws Exception {
        mockMvc.perform(post("/api/tx/evaluate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evaluateBody("0x1234", TestFixtures.NORMAL_TARGET, "100", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message", startsWith("fromAddress:")))
                .andExpect(jsonPath("$.path").value("/api/tx/evaluate"));
    }

    @Test
    void evaluateRejectsUnsupportedChain() throws Exception {
        String body = """
                {"fromAddress": "%s", "toAddress": "%s", "chain": "solana", "token": "USDC", "amountUsd": 100}
                """.formatted(TestFixtures.nextAddress(), TestFixtures.NORMAL_TARGET);

        mockMvc.perform(post("/api/tx/evaluate").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", startsWith("chain:")))
                .andExpect(jsonPath("$.message", containsString("solana")));
    }

    @Test
    void evaluateRejectsNegativeAmount() throws Exception {
        mockMvc.perform(post("/api/tx/evaluate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evaluateBody(TestFixtures.nextAddress(), TestFixtures.NORMAL_TARGET, "-5", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", startsWith("amountUsd:")));
    }

    @Test
    void evaluateRejectsMissingField() throws Exception {
        String body = """
                {"toAddress": "%s", "chain": "ethereum", "amountUsd": 100}
                """.formatted(TestFixtures.NORMAL_TARGET);

        mockMvc.perform(post("/api/tx/evaluate").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", startsWith("fromAddress:")))
                .andExpect(jsonPath("$.message", containsString("required field")));
    }

    @Test
    void evaluateRejectsMalformedJson() throws Exception {
        mockMvc.perform(post("/api/tx/evaluate").contentType(MediaType.APPLICATION_JSON).content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", startsWith("Request body could not be read")));
    }

    @Test
    void unknownPathReturnsApiErrorBody() throws Exception {
        mockMvc.perform(get("/api/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Resource not found: /api/does-not-exist"))
                .andExpect(jsonPath("$.path").value("/api/does-not-exist"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    void unsupportedMethodReturnsApiErrorBody() throws Exception {
        mockMvc.perform(post("/health"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.error").value("Method Not Allowed"))
                .andExpect(jsonPath("$.message", containsString("POST")))
                .andExpect(jsonPath("$.path").value("/health"));
    }

    @Test
    void unsupportedMediaTypeReturnsApiErrorBody() throws Exception {
        mockMvc.perform(post("/api/tx/evaluate").contentType(MediaType.TEXT_PLAIN).content("plain text"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.error").value("Unsupported Media Type"))
                .andExpect(jsonPath("$.path").value("/api/tx/evaluate"));
    }

    // --- GET /api/watchlist and POST /api/watchlist ---

    @Test
    void watchlistListsSeededEntries() throws Exception {
        mockMvc.perform(get("/api/watchlist"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$[*].address", hasItem(TestFixtures.BLACKLISTED_TARGET)))
                .andExpect(jsonPath("$[*].label", hasItem("Known Wallet Drainer (Local Threat Intel)")));
    }

    @Test
    void watchlistAddsNewAddressOnceAndKeepsFirstLabel() throws Exception {
        mockMvc.perform(post("/api/watchlist")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(watchlistBody(WATCHLIST_UPPER, "Test Drainer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.address").value(WATCHLIST_LOWER))
                .andExpect(jsonPath("$.label").value("Test Drainer"));

        mockMvc.perform(post("/api/watchlist")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(watchlistBody(WATCHLIST_LOWER, "Other Label")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.address").value(WATCHLIST_LOWER))
                .andExpect(jsonPath("$.label").value("Test Drainer"));

        mockMvc.perform(get("/api/watchlist"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.address == '" + WATCHLIST_LOWER + "')]", hasSize(1)));
    }

    @Test
    void watchlistUsesDefaultLabelWhenLabelIsMissing() throws Exception {
        String address = "0x" + "b".repeat(40);

        mockMvc.perform(post("/api/watchlist")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(watchlistBody(address, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.address").value(address))
                .andExpect(jsonPath("$.label").value("Manual Watchlist Entry (Runtime)"));
    }

    @Test
    void watchlistRejectsInvalidAddress() throws Exception {
        mockMvc.perform(post("/api/watchlist")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(watchlistBody("0xZZ", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", startsWith("address:")))
                .andExpect(jsonPath("$.path").value("/api/watchlist"));
    }

    @Test
    void watchlistRejectsMissingAddress() throws Exception {
        String body = """
                {"label": "missing address"}
                """;

        mockMvc.perform(post("/api/watchlist").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", startsWith("address:")))
                .andExpect(jsonPath("$.message", containsString("required field")));
    }
}

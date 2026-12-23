package com.esof401.txguard.service;

import com.esof401.txguard.model.AddressNormalizer;
import com.esof401.txguard.model.CalldataParser;
import com.esof401.txguard.model.Decision;
import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.model.EvaluationResponse;
import com.esof401.txguard.model.RuleFinding;
import com.esof401.txguard.rules.RiskRule;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Runs the validation layer, the rule engine and the trust-score model.
 * <ul>
 *   <li>Trust score starts at 100.</li>
 *   <li>Any veto finding sets the score to 0.</li>
 *   <li>Otherwise finding deltas are summed and clamped to 0-100.</li>
 *   <li>Decision bands: 70-100 ALLOW, 40-69 REVIEW, 0-39 BLOCK.</li>
 * </ul>
 */
@Service
public class TxEvaluationService {

    private static final Logger log = LoggerFactory.getLogger(TxEvaluationService.class);

    static final Set<String> SUPPORTED_CHAINS = Set.of("ethereum", "arbitrum", "base", "polygon");
    private static final String SUPPORTED_CHAINS_TEXT = SUPPORTED_CHAINS.stream().sorted().collect(Collectors.joining(", "));

    private static final int INITIAL_TRUST_SCORE = 100;
    private static final int MIN_TRUST_SCORE = 0;
    private static final int MAX_TRUST_SCORE = 100;

    private static final String VETO_RECOMMENDATION =
            "Transaction blocked: the destination address is on the known phishing/drainer blacklist.";

    private final List<RiskRule> rules;
    private final ThreatIntelStore threatIntelStore;
    private final MeterRegistry meterRegistry;

    public TxEvaluationService(List<RiskRule> rules,
                               ThreatIntelStore threatIntelStore,
                               MeterRegistry meterRegistry) {
        this.rules = rules.stream().sorted(Comparator.comparing(RiskRule::name)).toList();
        this.threatIntelStore = threatIntelStore;
        this.meterRegistry = meterRegistry;
    }

    public EvaluationResponse evaluate(EvaluationRequest request) {
        EvaluationRequest normalized = validateAndNormalize(request);

        List<RuleFinding> findings = new ArrayList<>();
        for (RiskRule rule : rules) {
            List<RuleFinding> ruleFindings = rule.evaluate(normalized);
            if (ruleFindings != null && !ruleFindings.isEmpty()) {
                findings.addAll(ruleFindings);
            }
        }

        boolean vetoed = findings.stream().anyMatch(RuleFinding::veto);
        int trustScore = score(findings, vetoed);
        Decision decision = Decision.fromScore(trustScore);
        List<String> triggeredRules = findings.stream().map(RuleFinding::signalCode).toList();
        String addressLabel = threatIntelStore.blacklistLabel(normalized.toAddress())
                .or(() -> threatIntelStore.verifiedProtocolLabel(normalized.toAddress()))
                .orElse(null);
        String detectedIntent = CalldataParser.analyze(normalized.calldata()).intent();

        EvaluationResponse response = new EvaluationResponse(
                newEvaluationId(),
                decision,
                trustScore,
                detectedIntent,
                addressLabel,
                triggeredRules,
                buildRecommendation(decision, findings, vetoed),
                Instant.now().truncatedTo(ChronoUnit.SECONDS));

        recordDecision(response, normalized.chain());
        return response;
    }

    /**
     * Layer 1: normalize addresses (trim + lowercase), validate address format,
     * chain, amount and return a request that holds only normalized values.
     */
    private EvaluationRequest validateAndNormalize(EvaluationRequest request) {
        if (request == null) {
            throw new InvalidRequestException("Request body is required");
        }
        String from = AddressNormalizer.normalizeValid(request.fromAddress());
        if (from == null) {
            throw InvalidRequestException.invalidAddress("fromAddress");
        }
        String to = AddressNormalizer.normalizeValid(request.toAddress());
        if (to == null) {
            throw InvalidRequestException.invalidAddress("toAddress");
        }
        String chain = request.chain() == null ? null : request.chain().trim().toLowerCase(Locale.ROOT);
        if (chain == null || !SUPPORTED_CHAINS.contains(chain)) {
            throw new InvalidRequestException("chain: unsupported network: " + request.chain()
                    + " (supported: " + SUPPORTED_CHAINS_TEXT + ")");
        }
        if (request.amountUsd() == null) {
            throw new InvalidRequestException("amountUsd: required field");
        }
        if (request.amountUsd().signum() < 0) {
            throw new InvalidRequestException("amountUsd: must not be negative");
        }
        return new EvaluationRequest(from, to, chain, request.token(), request.amountUsd(), request.calldata());
    }

    private static int score(List<RuleFinding> findings, boolean vetoed) {
        if (vetoed) {
            return MIN_TRUST_SCORE;
        }
        int score = INITIAL_TRUST_SCORE;
        for (RuleFinding finding : findings) {
            score += finding.scoreDelta();
        }
        return Math.max(MIN_TRUST_SCORE, Math.min(MAX_TRUST_SCORE, score));
    }

    private static String buildRecommendation(Decision decision, List<RuleFinding> findings, boolean vetoed) {
        if (vetoed) {
            return VETO_RECOMMENDATION;
        }
        List<String> reasons = findings.stream()
                .filter(finding -> finding.scoreDelta() < 0)
                .map(RuleFinding::reason)
                .toList();
        return switch (decision) {
            case BLOCK -> "Transaction blocked: " + String.join("; ", reasons) + ".";
            case REVIEW -> "Manual review required: " + String.join("; ", reasons) + ".";
            case ALLOW -> reasons.isEmpty()
                    ? "Clean transaction: no risk findings."
                    : "Transaction approved: " + String.join("; ", reasons) + ".";
        };
    }

    private static String newEvaluationId() {
        return "txg-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    private void recordDecision(EvaluationResponse response, String chain) {
        meterRegistry.counter("txguard.evaluations",
                "decision", response.decision().name(),
                "chain", chain).increment();

        switch (response.decision()) {
            case ALLOW -> log.atInfo()
                    .addKeyValue("evaluationId", response.evaluationId())
                    .addKeyValue("decision", "ALLOW")
                    .addKeyValue("trustScore", response.trustScore())
                    .addKeyValue("chain", chain)
                    .addKeyValue("triggeredRules", response.triggeredRules())
                    .log("Transaction evaluated");
            case REVIEW -> log.atWarn()
                    .addKeyValue("evaluationId", response.evaluationId())
                    .addKeyValue("decision", "REVIEW")
                    .addKeyValue("trustScore", response.trustScore())
                    .addKeyValue("chain", chain)
                    .addKeyValue("triggeredRules", response.triggeredRules())
                    .log("Transaction evaluated");
            case BLOCK -> log.atError()
                    .addKeyValue("evaluationId", response.evaluationId())
                    .addKeyValue("decision", "BLOCK")
                    .addKeyValue("trustScore", response.trustScore())
                    .addKeyValue("chain", chain)
                    .addKeyValue("triggeredRules", response.triggeredRules())
                    .log("Transaction evaluated");
        }
    }
}

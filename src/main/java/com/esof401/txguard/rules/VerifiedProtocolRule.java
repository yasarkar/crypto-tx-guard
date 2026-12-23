package com.esof401.txguard.rules;

import com.esof401.txguard.model.AddressNormalizer;
import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.model.RuleFinding;
import com.esof401.txguard.service.ThreatIntelStore;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Layer 2: target is a verified protocol (and not blacklisted) -> VERIFIED_PROTOCOL (+15, cap 100).
 * The bonus only changes the score when another finding has already lowered it.
 */
@Component
public class VerifiedProtocolRule implements RiskRule {

    public static final String SIGNAL = "VERIFIED_PROTOCOL";

    private static final int BONUS = 15;

    private final ThreatIntelStore threatIntelStore;

    public VerifiedProtocolRule(ThreatIntelStore threatIntelStore) {
        this.threatIntelStore = threatIntelStore;
    }

    @Override
    public String name() {
        return "VerifiedProtocolRule";
    }

    @Override
    public List<RuleFinding> evaluate(EvaluationRequest request) {
        String to = AddressNormalizer.normalize(request.toAddress());
        if (!AddressNormalizer.isValid(to) || threatIntelStore.isBlacklisted(to)) {
            return List.of();
        }
        return threatIntelStore.verifiedProtocolLabel(to)
                .map(label -> List.of(RuleFinding.bonus(name(), SIGNAL, BONUS,
                        "Destination address is a verified protocol: " + label)))
                .orElse(List.of());
    }
}

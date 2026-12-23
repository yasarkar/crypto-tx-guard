package com.esof401.txguard.rules;

import com.esof401.txguard.model.AddressNormalizer;
import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.model.RuleFinding;
import com.esof401.txguard.service.ThreatIntelStore;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Layer 2: target address in the blacklist -> veto (trust score 0, BLOCK).
 */
@Component
public class BlacklistRule implements RiskRule {

    public static final String SIGNAL = "BLACKLISTED_DESTINATION";

    private final ThreatIntelStore threatIntelStore;

    public BlacklistRule(ThreatIntelStore threatIntelStore) {
        this.threatIntelStore = threatIntelStore;
    }

    @Override
    public String name() {
        return "BlacklistRule";
    }

    @Override
    public List<RuleFinding> evaluate(EvaluationRequest request) {
        String to = AddressNormalizer.normalize(request.toAddress());
        if (!AddressNormalizer.isValid(to)) {
            return List.of();
        }
        return threatIntelStore.blacklistLabel(to)
                .map(label -> List.of(RuleFinding.veto(name(), SIGNAL,
                        "Destination address is on the blacklist: " + label)))
                .orElse(List.of());
    }
}

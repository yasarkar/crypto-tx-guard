package com.esof401.txguard.rules;

import com.esof401.txguard.model.AddressNormalizer;
import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.model.RuleFinding;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Layer 4: sender equals receiver, or transfer to the zero address (burn).
 * Emits a single SELF_OR_ZERO_TRANSFER signal when either condition holds.
 */
@Component
public class SelfOrZeroTransferRule implements RiskRule {

    public static final String SIGNAL = "SELF_OR_ZERO_TRANSFER";

    private static final String ZERO_ADDRESS = "0x" + "0".repeat(40);

    @Override
    public String name() {
        return "SelfOrZeroTransferRule";
    }

    @Override
    public List<RuleFinding> evaluate(EvaluationRequest request) {
        String from = AddressNormalizer.normalize(request.fromAddress());
        String to = AddressNormalizer.normalize(request.toAddress());
        if (!AddressNormalizer.isValid(to)) {
            return List.of();
        }
        if (from != null && from.equals(to)) {
            return List.of(RuleFinding.penalty(name(), SIGNAL, 25,
                    "Sender and recipient are the same address (self-transfer)"));
        }
        if (ZERO_ADDRESS.equals(to)) {
            return List.of(RuleFinding.penalty(name(), SIGNAL, 25,
                    "Transfer to the zero address (burn address)"));
        }
        return List.of();
    }
}

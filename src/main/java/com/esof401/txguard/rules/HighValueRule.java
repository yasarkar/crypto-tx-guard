package com.esof401.txguard.rules;

import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.model.RuleFinding;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * Layer 4: USD value thresholds.
 * <ul>
 *   <li>amountUsd > 50,000 -> HIGH_VALUE_CRITICAL (-35)</li>
 *   <li>10,000 < amountUsd <= 50,000 -> HIGH_VALUE (-20)</li>
 * </ul>
 * The two signals are mutually exclusive: a critical transfer emits only HIGH_VALUE_CRITICAL.
 */
@Component
public class HighValueRule implements RiskRule {

    public static final String SIGNAL_HIGH_VALUE_CRITICAL = "HIGH_VALUE_CRITICAL";
    public static final String SIGNAL_HIGH_VALUE = "HIGH_VALUE";

    static final BigDecimal CRITICAL_THRESHOLD = new BigDecimal("50000");
    static final BigDecimal HIGH_THRESHOLD = new BigDecimal("10000");

    @Override
    public String name() {
        return "HighValueRule";
    }

    @Override
    public List<RuleFinding> evaluate(EvaluationRequest request) {
        BigDecimal amountUsd = request.amountUsd();
        if (amountUsd == null || amountUsd.signum() < 0) {
            return List.of();
        }
        if (amountUsd.compareTo(CRITICAL_THRESHOLD) > 0) {
            return List.of(RuleFinding.penalty(name(), SIGNAL_HIGH_VALUE_CRITICAL, 35,
                    "Transaction amount exceeds 50,000 USD (high financial exposure): " + amountUsd.toPlainString() + " USD"));
        }
        if (amountUsd.compareTo(HIGH_THRESHOLD) > 0) {
            return List.of(RuleFinding.penalty(name(), SIGNAL_HIGH_VALUE, 20,
                    "Transaction amount exceeds 10,000 USD (high financial exposure): " + amountUsd.toPlainString() + " USD"));
        }
        return List.of();
    }
}

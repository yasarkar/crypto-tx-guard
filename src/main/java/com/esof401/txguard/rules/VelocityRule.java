package com.esof401.txguard.rules;

import com.esof401.txguard.model.AddressNormalizer;
import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.model.RuleFinding;
import com.esof401.txguard.service.VelocityTracker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Layer 4: velocity check. The evaluated request counts toward the window.
 * The 5th (and later) attempt from the same sender within the window -> VELOCITY_ANOMALY (-35).
 */
@Component
public class VelocityRule implements RiskRule {

    public static final String SIGNAL = "VELOCITY_ANOMALY";

    private final VelocityTracker velocityTracker;
    private final int maxAttempts;

    public VelocityRule(VelocityTracker velocityTracker,
                        @Value("${txguard.velocity.max-attempts:5}") int maxAttempts) {
        this.velocityTracker = velocityTracker;
        this.maxAttempts = maxAttempts;
    }

    @Override
    public String name() {
        return "VelocityRule";
    }

    @Override
    public List<RuleFinding> evaluate(EvaluationRequest request) {
        String from = AddressNormalizer.normalize(request.fromAddress());
        if (!AddressNormalizer.isValid(from)) {
            return List.of();
        }
        int attempts = velocityTracker.record(from, Instant.now());
        if (attempts >= maxAttempts) {
            return List.of(RuleFinding.penalty(name(), SIGNAL, 35,
                    "Too many transaction attempts from the same sender in a short period: " + attempts + " attempts"));
        }
        return List.of();
    }
}

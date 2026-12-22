package com.esof401.txguard.controller;

import com.esof401.txguard.model.HealthResponse;
import com.esof401.txguard.rules.RiskRule;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@RestController
public class HealthController {

    private static final String SERVICE_NAME = "crypto-tx-guard";

    private final int activeRuleCount;
    private final String studentId;

    public HealthController(List<RiskRule> rules,
                            @Value("${txguard.student-id:20222022429}") String studentId) {
        this.activeRuleCount = rules.size();
        this.studentId = studentId;
    }

    @GetMapping("/health")
    public HealthResponse health() {
        return new HealthResponse(
                "UP",
                SERVICE_NAME,
                activeRuleCount,
                studentId,
                Instant.now().truncatedTo(ChronoUnit.SECONDS));
    }
}

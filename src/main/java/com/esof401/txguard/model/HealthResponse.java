package com.esof401.txguard.model;

import java.time.Instant;

/**
 * Response of GET /health: application status, active rule count and the student id
 * used as identity evidence in screenshots.
 */
public record HealthResponse(
        String status,
        String service,
        int activeRuleCount,
        String studentId,
        Instant timestamp
) {
}

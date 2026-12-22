package com.esof401.txguard.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * Evaluation result returned by POST /api/tx/evaluate.
 * triggeredRules contains only the signal codes defined in the scoring table.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record EvaluationResponse(
        String evaluationId,
        Decision decision,
        int trustScore,
        String detectedIntent,
        String addressLabel,
        List<String> triggeredRules,
        String recommendation,
        Instant evaluatedAt
) {
}

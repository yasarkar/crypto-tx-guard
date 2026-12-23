package com.esof401.txguard.model;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Transaction evaluation request. Addresses may arrive in any case;
 * the service normalizes them (trim + lowercase) before validation and scoring.
 */
public record EvaluationRequest(
        @NotBlank(message = "required field")
        String fromAddress,
        @NotBlank(message = "required field")
        String toAddress,
        @NotBlank(message = "required field")
        String chain,
        String token,
        @NotNull(message = "required field")
        @DecimalMin(value = "0", message = "must be 0 or greater")
        BigDecimal amountUsd,
        String calldata
) {
}

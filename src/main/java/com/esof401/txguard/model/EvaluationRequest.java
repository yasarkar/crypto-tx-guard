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
        @NotBlank(message = "zorunlu alan")
        String fromAddress,
        @NotBlank(message = "zorunlu alan")
        String toAddress,
        @NotBlank(message = "zorunlu alan")
        String chain,
        String token,
        @NotNull(message = "zorunlu alan")
        @DecimalMin(value = "0", message = "0 veya daha buyuk olmali")
        BigDecimal amountUsd,
        String calldata
) {
}

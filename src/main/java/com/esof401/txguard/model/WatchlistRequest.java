package com.esof401.txguard.model;

import jakarta.validation.constraints.NotBlank;

/**
 * Request body of POST /api/watchlist: address is required, label is optional.
 */
public record WatchlistRequest(
        @NotBlank(message = "required field")
        String address,
        String label
) {
}

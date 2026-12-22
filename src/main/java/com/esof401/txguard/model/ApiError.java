package com.esof401.txguard.model;

import java.time.Instant;

/**
 * Error body for rejected requests (400 Bad Request).
 */
public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path
) {
}

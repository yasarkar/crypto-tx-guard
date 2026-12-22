package com.esof401.txguard.service;

/**
 * Thrown when a request fails the validation layer (layer 1).
 * Handled by GlobalExceptionHandler and returned as 400 Bad Request.
 */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }

    public static InvalidRequestException invalidAddress(String field) {
        return new InvalidRequestException(
                field + ": gecerli bir EVM adresi olmalidir (0x + 40 hex karakter)");
    }
}

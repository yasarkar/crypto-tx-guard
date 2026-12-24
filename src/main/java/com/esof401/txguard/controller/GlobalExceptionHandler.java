package com.esof401.txguard.controller;

import com.esof401.txguard.model.ApiError;
import com.esof401.txguard.service.InvalidRequestException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.stream.Collectors;

/**
 * Returns the same ApiError JSON body for every error response
 * (timestamp, status, error, message, path).
 * Standard Spring MVC errors (400, 404, 405, 415, ...) are handled by
 * ResponseEntityExceptionHandler and customised in handleExceptionInternal.
 * Client errors are logged at WARN, unexpected errors at ERROR.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<ApiError> handleInvalidRequest(InvalidRequestException ex, HttpServletRequest request) {
        String path = request.getRequestURI();
        logRejected(HttpStatus.BAD_REQUEST.value(), path, ex.getMessage());
        return ResponseEntity.badRequest().body(body(HttpStatus.BAD_REQUEST, ex.getMessage(), path));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
        String path = request.getRequestURI();
        log.atError()
                .setCause(ex)
                .addKeyValue("path", path)
                .log("Unexpected server error");
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        return ResponseEntity.status(status).body(body(status, "Unexpected server error", path));
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body,
                                                              HttpHeaders headers, HttpStatusCode statusCode,
                                                              WebRequest request) {
        String path = path(request);
        String message = messageFor(ex, statusCode, path);
        logRejected(statusCode.value(), path, message);
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        ApiError error = status != null
                ? body(status, message, path)
                : new ApiError(Instant.now().truncatedTo(ChronoUnit.SECONDS), statusCode.value(),
                        "Error", message, path);
        return new ResponseEntity<>(error, headers, statusCode);
    }

    private static String messageFor(Exception ex, HttpStatusCode statusCode, String path) {
        if (ex instanceof MethodArgumentNotValidException validation) {
            return validation.getBindingResult().getFieldErrors().stream()
                    .map(error -> error.getField() + ": " + error.getDefaultMessage())
                    .sorted()
                    .collect(Collectors.joining("; "));
        }
        if (ex instanceof HttpMessageNotReadableException) {
            return "Request body could not be read: valid JSON expected";
        }
        if (statusCode.value() == HttpStatus.NOT_FOUND.value()) {
            return "Resource not found: " + path;
        }
        String message = ex.getMessage();
        return (message == null || message.isBlank()) ? "Request could not be processed" : message;
    }

    private static void logRejected(int status, String path, String reason) {
        log.atWarn()
                .addKeyValue("status", status)
                .addKeyValue("path", path)
                .addKeyValue("reason", reason)
                .log("Request rejected");
    }

    private static ApiError body(HttpStatus status, String message, String path) {
        return new ApiError(
                Instant.now().truncatedTo(ChronoUnit.SECONDS),
                status.value(),
                status.getReasonPhrase(),
                message,
                path);
    }

    private static String path(WebRequest request) {
        return request instanceof ServletWebRequest servletRequest
                ? servletRequest.getRequest().getRequestURI()
                : "";
    }
}

package com.esof401.txguard.controller;

import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Prometheus metrics endpoint required by the assignment brief.
 * GET /metrics returns the Micrometer Prometheus registry content directly
 * (HTTP 200, Prometheus text exposition format); there is no redirect.
 */
@RestController
public class MetricsController {

    public static final String PROMETHEUS_CONTENT_TYPE = "text/plain;version=0.0.4;charset=utf-8";

    private final PrometheusMeterRegistry meterRegistry;

    public MetricsController(PrometheusMeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @GetMapping(value = "/metrics", produces = PROMETHEUS_CONTENT_TYPE)
    public String metrics() {
        return meterRegistry.scrape();
    }
}

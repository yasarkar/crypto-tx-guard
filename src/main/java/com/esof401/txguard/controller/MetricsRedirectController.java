package com.esof401.txguard.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Alias for the metrics endpoint.
 * GET /metrics redirects (HTTP 302) to the Spring Boot Actuator Prometheus
 * endpoint, so the assignment wording ("expose a /metrics endpoint") is met
 * while Prometheus keeps scraping /actuator/prometheus directly.
 */
@Controller
public class MetricsRedirectController {

    @GetMapping("/metrics")
    public String metrics() {
        return "redirect:/actuator/prometheus";
    }
}

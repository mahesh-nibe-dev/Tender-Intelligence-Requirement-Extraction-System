package com.analyzertensor.tis.api.health;

import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes a lightweight REST health-check endpoint for verifying application readiness.
 */
@RestController
@RequestMapping("/api/v1")
public class HealthController {

    private final String applicationName;
    private final String applicationVersion;

    public HealthController(
            @Value("${spring.application.name:tender-intelligence-system}") String applicationName,
            @Value("${tis.version:0.1.0-SNAPSHOT}") String applicationVersion) {
        this.applicationName = applicationName;
        this.applicationVersion = applicationVersion;
    }

    @GetMapping("/health")
    public ResponseEntity<HealthResponse> health() {
        HealthResponse response = new HealthResponse(
                "UP",
                applicationName,
                applicationVersion,
                Instant.now()
        );
        return ResponseEntity.ok(response);
    }
}

package com.analyzertensor.tis.api.health;

import java.time.Instant;

/**
 * Response payload returned by the application health-check endpoint.
 */
public record HealthResponse(
        String status,
        String service,
        String version,
        Instant timestamp
) {
}

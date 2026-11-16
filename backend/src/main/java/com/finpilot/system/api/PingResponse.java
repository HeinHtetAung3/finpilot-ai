package com.finpilot.system.api;

import java.time.Instant;

/**
 * API DTO for the connectivity check. Deliberately minimal: no version, host or configuration details.
 */
public record PingResponse(String status, String service, Instant time) {
}

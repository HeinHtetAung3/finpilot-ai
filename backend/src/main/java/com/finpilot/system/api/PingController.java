package com.finpilot.system.api;

import java.time.Clock;
import java.time.Instant;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lightweight API connectivity check used by the frontend status page.
 * Unlike {@code /actuator/health} it does not touch the database — it proves the API layer is reachable.
 */
@RestController
@RequestMapping("/api/v1/system")
public class PingController {

    static final String SERVICE_NAME = "finpilot-api";

    private final Clock clock;

    public PingController(Clock clock) {
        this.clock = clock;
    }

    @GetMapping("/ping")
    public PingResponse ping() {
        return new PingResponse("ok", SERVICE_NAME, Instant.now(clock));
    }
}

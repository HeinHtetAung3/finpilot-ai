package com.finpilot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point of the FinPilot AI demo API — a modular monolith.
 * Each top-level package below {@code com.finpilot} is a module (config, security, common, system, ...).
 */
@SpringBootApplication
public class FinPilotApplication {

    public static void main(String[] args) {
        SpringApplication.run(FinPilotApplication.class, args);
    }
}

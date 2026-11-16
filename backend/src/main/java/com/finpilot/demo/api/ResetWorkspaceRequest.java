package com.finpilot.demo.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Explicit confirmation for a destructive action: the client must send the literal word {@code RESET}
 * (the UI makes the visitor type it), so a stray or replayed request cannot wipe a workspace by accident.
 */
public record ResetWorkspaceRequest(
        @NotNull @Pattern(regexp = "RESET", message = "must be exactly RESET") String confirmation) {
}

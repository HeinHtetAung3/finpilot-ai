package com.finpilot.demo.api;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** Request to act as another identity of the caller's own workspace. */
public record SwitchActorRequest(@NotNull UUID actorId) {
}

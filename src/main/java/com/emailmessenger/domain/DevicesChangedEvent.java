package com.emailmessenger.domain;

import java.util.List;

/**
 * The user's signed-in devices (API tokens) changed: a sign-in, or tokens
 * revoked. Fanned out by {@code ChatEventStream} as {@code devices-changed};
 * the streams opened with a revoked token are completed instead
 * ({@code docs/API.md} §5.24).
 */
public record DevicesChangedEvent(Long userId, List<Long> revokedTokenIds) {

    public DevicesChangedEvent {
        revokedTokenIds = List.copyOf(revokedTokenIds);
    }

    public static DevicesChangedEvent signedIn(Long userId) {
        return new DevicesChangedEvent(userId, List.of());
    }
}

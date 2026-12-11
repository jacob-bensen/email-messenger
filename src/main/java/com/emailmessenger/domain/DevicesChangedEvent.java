package com.emailmessenger.domain;

import java.util.Set;

/**
 * The user's signed-in devices (API tokens) changed: a sign-in issued a token
 * or tokens were revoked. Fanned out by {@code ChatEventStream} as
 * {@code devices-changed}; the open streams of {@link #revokedTokenIds} are
 * closed instead, so those clients' reconnect is refused ({@code docs/API.md}
 * §5.24).
 */
public record DevicesChangedEvent(Long userId, Set<Long> revokedTokenIds) {

    public DevicesChangedEvent {
        revokedTokenIds = Set.copyOf(revokedTokenIds);
    }

    public static DevicesChangedEvent signedIn(Long userId) {
        return new DevicesChangedEvent(userId, Set.of());
    }

    public static DevicesChangedEvent revoked(Long userId, Set<Long> tokenIds) {
        return new DevicesChangedEvent(userId, tokenIds);
    }
}

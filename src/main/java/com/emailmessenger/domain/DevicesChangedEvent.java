package com.emailmessenger.domain;

import java.util.Set;

/**
 * The user's signed-in apps changed: an API sign-in, a sign-out, or devices
 * revoked from the website, the API, a password change or a password reset.
 * {@code ChatEventStream} sends {@code devices-changed} to the user's open
 * streams and then closes the ones opened with a revoked token, so that
 * device learns at once ({@code docs/API.md} §5.24).
 */
public record DevicesChangedEvent(Long userId, Set<Long> revokedTokenIds) {

    public DevicesChangedEvent {
        revokedTokenIds = Set.copyOf(revokedTokenIds);
    }

    public static DevicesChangedEvent signedIn(Long userId) {
        return new DevicesChangedEvent(userId, Set.of());
    }
}

package com.emailmessenger.domain;

import java.util.Set;

/**
 * The user's signed-in apps (API tokens) changed: a sign-in, a sign-out or a
 * revoke. {@code activeTokenIds} are the user's unexpired tokens after the
 * change; {@code ChatEventStream} sends {@code devices-changed} to the API
 * streams opened with one of them and closes the others, whose token is gone
 * ({@code docs/API.md} §5.24).
 */
public record DevicesChangedEvent(Long userId, Set<Long> activeTokenIds) {

    public DevicesChangedEvent {
        activeTokenIds = Set.copyOf(activeTokenIds);
    }
}

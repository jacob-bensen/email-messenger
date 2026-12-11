package com.emailmessenger.auth;

import com.emailmessenger.domain.DevicesChangedEvent;
import com.emailmessenger.repository.ApiTokenRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * The user's signed-in apps (API tokens) and signing them out. Shared by the
 * website's /account page and {@code /api/v1/account/devices}; every query is
 * scoped to the owner, so a foreign token id behaves like an unknown one.
 * Every revocation that removed a token publishes a {@link DevicesChangedEvent}
 * naming it, so its open event streams close ({@code docs/API.md} §5.24).
 */
@Service
public class SignedInDeviceService {

    private final ApiTokenRepository tokens;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    SignedInDeviceService(ApiTokenRepository tokens, Clock clock, ApplicationEventPublisher events) {
        this.tokens = tokens;
        this.clock = clock;
        this.events = events;
    }

    /** Unexpired tokens, most recently used first. {@code currentTokenId} is null on the website. */
    @Transactional(readOnly = true)
    public List<SignedInDevice> list(long userId, Long currentTokenId) {
        return tokens.findActiveByUserId(userId, LocalDateTime.now(clock)).stream()
                .map(t -> new SignedInDevice(t.getId(), t.getDeviceName(), t.getCreatedAt(),
                        t.getLastUsedAt(), t.getExpiresAt(), t.getId().equals(currentTokenId)))
                .toList();
    }

    /**
     * Signs one device out (the API's own sign-out too). False when the token
     * is unknown, expired, already revoked or not the user's.
     */
    @Transactional
    public boolean revoke(long userId, long tokenId) {
        boolean revoked = tokens.deleteActiveByIdAndUserId(tokenId, userId, LocalDateTime.now(clock)) > 0;
        if (revoked) {
            events.publishEvent(new DevicesChangedEvent(userId, List.of(tokenId)));
        }
        return revoked;
    }

    /** Revokes the user's unexpired tokens except {@code keepTokenId} (null keeps none); returns how many. */
    @Transactional
    public int revokeAllExcept(long userId, Long keepTokenId) {
        List<Long> ids = tokens.findActiveIdsByUserId(userId, LocalDateTime.now(clock)).stream()
                .filter(id -> !id.equals(keepTokenId))
                .toList();
        if (ids.isEmpty()) {
            return 0;
        }
        int revoked = tokens.deleteByUserIdAndIdIn(userId, ids);
        events.publishEvent(new DevicesChangedEvent(userId, ids));
        return revoked;
    }
}

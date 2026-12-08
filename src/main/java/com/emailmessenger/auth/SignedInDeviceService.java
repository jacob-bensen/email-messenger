package com.emailmessenger.auth;

import com.emailmessenger.domain.ApiToken;
import com.emailmessenger.domain.DevicesChangedEvent;
import com.emailmessenger.repository.ApiTokenRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The user's signed-in apps (API tokens) and signing them out. Shared by the
 * website's /account page and {@code /api/v1/account/devices}; every query is
 * scoped to the owner, so a foreign token id behaves like an unknown one.
 * Every revocation that removed a token publishes {@link DevicesChangedEvent}.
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

    /** False when the token is unknown, expired, already revoked or not the user's. */
    @Transactional
    public boolean revoke(long userId, long tokenId) {
        boolean revoked = tokens.deleteActiveByIdAndUserId(tokenId, userId, LocalDateTime.now(clock)) > 0;
        if (revoked) {
            events.publishEvent(new DevicesChangedEvent(userId, Set.of(tokenId)));
        }
        return revoked;
    }

    /** Revokes the user's unexpired tokens except {@code keepTokenId} (null keeps none); returns how many. */
    @Transactional
    public int revokeAllExcept(long userId, Long keepTokenId) {
        LocalDateTime now = LocalDateTime.now(clock);
        // Read before deleting: the ids say which open event streams to close.
        Set<Long> revokedIds = tokens.findActiveByUserId(userId, now).stream()
                .map(ApiToken::getId)
                .filter(id -> !Objects.equals(id, keepTokenId))
                .collect(Collectors.toSet());
        int revoked = keepTokenId == null
                ? tokens.deleteActiveByUserId(userId, now)
                : tokens.deleteActiveByUserIdExcept(userId, keepTokenId, now);
        if (revoked > 0) {
            events.publishEvent(new DevicesChangedEvent(userId, revokedIds));
        }
        return revoked;
    }
}

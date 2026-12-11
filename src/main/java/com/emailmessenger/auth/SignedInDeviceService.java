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
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The user's signed-in apps (API tokens) and signing them out. Shared by the
 * website's /account page and {@code /api/v1/account/devices}; every query is
 * scoped to the owner, so a foreign token id behaves like an unknown one.
 * Every revoke that matched publishes a {@link DevicesChangedEvent}, which
 * also closes the revoked tokens' open event streams.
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
        if (tokens.deleteActiveByIdAndUserId(tokenId, userId, LocalDateTime.now(clock)) == 0) {
            return false;
        }
        events.publishEvent(DevicesChangedEvent.revoked(userId, Set.of(tokenId)));
        return true;
    }

    /** Revokes the user's unexpired tokens except {@code keepTokenId} (null keeps none); returns how many. */
    @Transactional
    public int revokeAllExcept(long userId, Long keepTokenId) {
        Set<Long> ids = tokens.findActiveByUserId(userId, LocalDateTime.now(clock)).stream()
                .map(ApiToken::getId)
                .filter(id -> !id.equals(keepTokenId))
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return 0;
        }
        int revoked = tokens.deleteByUserIdAndIdIn(userId, ids);
        events.publishEvent(DevicesChangedEvent.revoked(userId, ids));
        return revoked;
    }
}

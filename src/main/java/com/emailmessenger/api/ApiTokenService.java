package com.emailmessenger.api;

import com.emailmessenger.domain.ApiToken;
import com.emailmessenger.domain.DevicesChangedEvent;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.ApiTokenRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;

/**
 * Issues and checks the opaque bearer tokens of {@code /api/v1}. The raw token
 * is returned once at sign-in and never stored; lookups go by its SHA-256.
 */
@Service
class ApiTokenService {

    static final Duration TOKEN_LIFETIME = Duration.ofDays(30);
    static final int MAX_DEVICE_NAME_LENGTH = 100;

    // Writing last_used_at on every request would turn each read into a write;
    // once per few minutes is enough to show "last active" per device.
    private static final Duration LAST_USED_GRANULARITY = Duration.ofMinutes(5);

    private final ApiTokenRepository tokens;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final SecureRandom random = new SecureRandom();

    ApiTokenService(ApiTokenRepository tokens, Clock clock, ApplicationEventPublisher events) {
        this.tokens = tokens;
        this.clock = clock;
        this.events = events;
    }

    record IssuedToken(String rawToken, LocalDateTime expiresAt) {}

    @Transactional
    IssuedToken issue(User user, String deviceName) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime expiresAt = now.plus(TOKEN_LIFETIME);
        tokens.save(new ApiToken(user, hash(raw), trimDeviceName(deviceName), now, expiresAt));
        events.publishEvent(DevicesChangedEvent.signedIn(user.getId()));
        return new IssuedToken(raw, expiresAt);
    }

    /** The principal for a valid, unexpired token whose user is still enabled. */
    @Transactional
    Optional<ApiPrincipal> authenticate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        LocalDateTime now = LocalDateTime.now(clock);
        return tokens.findWithUserByTokenHash(hash(rawToken))
                .filter(token -> !token.isExpired(now))
                .filter(token -> token.getUser().isEnabled())
                .map(token -> {
                    LocalDateTime last = token.getLastUsedAt();
                    if (last == null || last.plus(LAST_USED_GRANULARITY).isBefore(now)) {
                        token.setLastUsedAt(now);
                    }
                    return new ApiPrincipal(token.getUser().getId(), token.getUser().getEmail(), token.getId());
                });
    }

    /** Sign-out of the calling token (§5.3); its own event stream is closed too. */
    @Transactional
    void revoke(ApiPrincipal principal) {
        tokens.deleteById(principal.tokenId());
        events.publishEvent(DevicesChangedEvent.revoked(principal.userId(), Set.of(principal.tokenId())));
    }

    static String hash(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required but unavailable", e);
        }
    }

    private static String trimDeviceName(String deviceName) {
        if (deviceName == null || deviceName.isBlank()) {
            return null;
        }
        String trimmed = deviceName.trim();
        return trimmed.length() > MAX_DEVICE_NAME_LENGTH ? trimmed.substring(0, MAX_DEVICE_NAME_LENGTH) : trimmed;
    }
}

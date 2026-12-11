package com.emailmessenger.api;

import com.emailmessenger.auth.SignedInDeviceService;
import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.DevicesChangedEvent;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.ApiTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * docs/API.md §5.24 {@code devices-changed}: sign-ins and every revoke path
 * of the shared device service publish, with the revoked token ids (whose
 * streams are closed); a revoke that matched nothing publishes nothing.
 */
@SpringBootTest
@Transactional
@RecordApplicationEvents
class DevicesChangedEventPublishingTest {

    @Autowired ApplicationEvents events;
    @Autowired UserService userService;
    @Autowired ApiTokenService tokenService;
    @Autowired SignedInDeviceService devices;
    @Autowired ApiTokenRepository tokens;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        events.clear();
    }

    @Test
    void signInPublishesWithNothingRevoked() {
        tokenService.issue(owner, "Pixel 9");

        assertThat(events.stream(DevicesChangedEvent.class))
                .containsExactly(new DevicesChangedEvent(owner.getId(), Set.of()));
    }

    @Test
    void revokesPublishTheRevokedTokenIds() {
        long pixel = issue("Pixel 9");
        long ipad = issue("iPad");
        long tablet = issue("Tablet");
        events.clear();

        assertThat(devices.revoke(owner.getId(), pixel)).isTrue();
        assertThat(devices.revokeAllExcept(owner.getId(), tablet)).isEqualTo(1);
        assertThat(devices.revokeAllExcept(owner.getId(), null)).isEqualTo(1);

        assertThat(events.stream(DevicesChangedEvent.class)).containsExactly(
                new DevicesChangedEvent(owner.getId(), Set.of(pixel)),
                new DevicesChangedEvent(owner.getId(), Set.of(ipad)),
                new DevicesChangedEvent(owner.getId(), Set.of(tablet)));
        assertThat(tokens.findActiveByUserId(owner.getId(), java.time.LocalDateTime.now())).isEmpty();
    }

    @Test
    void revokesThatMatchNothingPublishNothing() {
        assertThat(devices.revoke(owner.getId(), 999_999L)).isFalse();
        assertThat(devices.revokeAllExcept(owner.getId(), null)).isZero();

        assertThat(events.stream(DevicesChangedEvent.class)).isEmpty();
    }

    private long issue(String name) {
        tokenService.issue(owner, name);
        return tokens.findActiveByUserId(owner.getId(), java.time.LocalDateTime.now()).stream()
                .filter(t -> name.equals(t.getDeviceName()))
                .findFirst().orElseThrow().getId();
    }
}

package com.emailmessenger.web;

import com.emailmessenger.auth.AccountService;
import com.emailmessenger.auth.SignedInDeviceService;
import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.ApiToken;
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

import java.time.LocalDateTime;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * docs/API.md §5.24 {@code devices-changed}: every path that removes a
 * signed-in app names the revoked token ids, and a refused revoke publishes
 * nothing. (An API sign-in publishing is covered by {@code ApiTokenServiceTest}.)
 */
@SpringBootTest
@Transactional
@RecordApplicationEvents
class DevicesChangedEventPublishingTest {

    @Autowired ApplicationEvents events;
    @Autowired UserService userService;
    @Autowired SignedInDeviceService devices;
    @Autowired AccountService accounts;
    @Autowired ApiTokenRepository tokens;

    private User owner;
    private long phone;
    private long tablet;

    @BeforeEach
    void setUp() {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        phone = token("phone-hash");
        tablet = token("tablet-hash");
        events.clear();
    }

    @Test
    void revokingOneDeviceNamesThatToken() {
        assertThat(devices.revoke(owner.getId(), phone)).isTrue();

        assertThat(events.stream(DevicesChangedEvent.class))
                .containsExactly(new DevicesChangedEvent(owner.getId(), Set.of(phone)));
    }

    @Test
    void signOutOthersNamesEveryOtherToken() {
        assertThat(devices.revokeAllExcept(owner.getId(), tablet)).isEqualTo(1);
        assertThat(devices.revokeAllExcept(owner.getId(), null)).isEqualTo(1);

        assertThat(events.stream(DevicesChangedEvent.class)).containsExactly(
                new DevicesChangedEvent(owner.getId(), Set.of(phone)),
                new DevicesChangedEvent(owner.getId(), Set.of(tablet)));
    }

    @Test
    void passwordChangeRevokesTheOtherDevices() {
        accounts.changePassword(owner, "correct-horse", "another-horse", tablet);

        assertThat(events.stream(DevicesChangedEvent.class))
                .containsExactly(new DevicesChangedEvent(owner.getId(), Set.of(phone)));
    }

    @Test
    void refusedOrEmptyRevocationsPublishNothing() {
        assertThat(devices.revoke(owner.getId(), 999_999L)).isFalse();
        assertThat(devices.revoke(owner.getId() + 1, phone)).isFalse();
        devices.revokeAllExcept(owner.getId(), null);
        events.clear();
        assertThat(devices.revokeAllExcept(owner.getId(), null)).isZero();

        assertThat(events.stream(DevicesChangedEvent.class)).isEmpty();
    }

    private long token(String hash) {
        LocalDateTime now = LocalDateTime.now();
        return tokens.save(new ApiToken(owner, hash, "Phone", now, now.plusDays(30))).getId();
    }
}

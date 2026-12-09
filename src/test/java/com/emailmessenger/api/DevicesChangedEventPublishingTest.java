package com.emailmessenger.api;

import com.emailmessenger.auth.AccountService;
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

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * docs/API.md §5.24 {@code devices-changed}: sign-ins and revokes (API,
 * website and password changes alike) publish the surviving token ids, and a
 * revoke that removed nothing publishes nothing.
 */
@SpringBootTest
@Transactional
@RecordApplicationEvents
class DevicesChangedEventPublishingTest {

    @Autowired ApplicationEvents events;
    @Autowired UserService userService;
    @Autowired ApiTokenService tokens;
    @Autowired ApiTokenRepository tokenRepository;
    @Autowired SignedInDeviceService devices;
    @Autowired AccountService accounts;
    @Autowired Clock clock;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        events.clear();
    }

    @Test
    void signInPublishesTheNewTokenAmongTheActiveOnes() {
        tokens.issue(owner, "Pixel 9");
        tokens.issue(owner, "iPad");

        List<DevicesChangedEvent> published = published();
        assertThat(published).hasSize(2);
        assertThat(published.get(0).activeTokenIds()).hasSize(1);
        assertThat(published.get(1).activeTokenIds()).containsExactlyInAnyOrderElementsOf(activeIds());
        assertThat(published).allMatch(e -> e.userId().equals(owner.getId()));
    }

    @Test
    void revokingOneDevicePublishesTheSurvivors() {
        tokens.issue(owner, "Pixel 9");
        tokens.issue(owner, "iPad");
        List<Long> ids = activeIds();
        events.clear();

        assertThat(devices.revoke(owner.getId(), ids.get(0))).isTrue();

        assertThat(published()).singleElement()
                .satisfies(e -> assertThat(e.activeTokenIds()).containsExactly(ids.get(1)));
    }

    @Test
    void signingOutOthersAndPasswordChangesPublish() {
        tokens.issue(owner, "Pixel 9");
        tokens.issue(owner, "iPad");
        Long keep = activeIds().get(0);
        events.clear();

        assertThat(devices.revokeAllExcept(owner.getId(), keep)).isEqualTo(1);
        assertThat(published()).singleElement()
                .satisfies(e -> assertThat(e.activeTokenIds()).containsExactly(keep));

        events.clear();
        accounts.changePassword(owner, "correct-horse", "another-horse", null);
        assertThat(published()).singleElement()
                .satisfies(e -> assertThat(e.activeTokenIds()).isEmpty());
    }

    @Test
    void revokesThatRemoveNothingPublishNothing() {
        assertThat(devices.revoke(owner.getId(), 999_999L)).isFalse();
        assertThat(devices.revokeAllExcept(owner.getId(), null)).isZero();
        accounts.changePassword(owner, "correct-horse", "another-horse", null);

        assertThat(published()).isEmpty();
    }

    private List<DevicesChangedEvent> published() {
        return events.stream(DevicesChangedEvent.class).toList();
    }

    private List<Long> activeIds() {
        return tokenRepository.findActiveByUserId(owner.getId(), LocalDateTime.now(clock)).stream()
                .map(t -> t.getId())
                .sorted()
                .toList();
    }
}

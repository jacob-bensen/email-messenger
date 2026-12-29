package com.emailmessenger.service;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.SignatureSnapshot;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureSnapshotServiceTest {

    private final Message message = new Message(new EmailThread(null, "s", "<r@x>"),
            new Participant(null, "Ada@X.com", "Ada"), "s", "body", null, LocalDateTime.of(2026, 1, 2, 9, 0));

    @Test
    void aCardRoundTripsThroughItsSnapshot() {
        SignatureCard card = new SignatureCard("text", "Engineer", "Acme",
                List.of(new SignatureCard.Phone("Mobile", "+1 555\t0100", "+15550100"),
                        new SignatureCard.Phone(null, "555 0200", "5550200")),
                List.of("https://a.example", "https://b.example"));

        SignatureSnapshot snapshot = SignatureSnapshotService.snapshotOf(message, 7L, Optional.of(card));

        assertThat(snapshot.isHasCard()).isTrue();
        assertThat(snapshot.getSenderEmail()).isEqualTo("ada@x.com");
        assertThat(snapshot.getOwnerId()).isEqualTo(7L);
        assertThat(SignatureSnapshotService.cardOf(snapshot)).isEqualTo(new SignatureCard("", "Engineer", "Acme",
                List.of(new SignatureCard.Phone("Mobile", "+1 555 0100", "+15550100"),
                        new SignatureCard.Phone(null, "555 0200", "5550200")),
                List.of("https://a.example", "https://b.example")));
    }

    @Test
    void noCardOrACardWithoutDetailsIsStoredAsParsedWithoutACard() {
        SignatureSnapshot none = SignatureSnapshotService.snapshotOf(message, 7L, Optional.empty());
        SignatureSnapshot bare = SignatureSnapshotService.snapshotOf(message, 7L,
                Optional.of(new SignatureCard("Thanks", null, null, List.of(), List.of())));

        assertThat(none.isHasCard()).isFalse();
        assertThat(bare.isHasCard()).isFalse();
        assertThat(bare.getPhones()).isNull();
    }
}

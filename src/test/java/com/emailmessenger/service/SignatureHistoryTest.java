package com.emailmessenger.service;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureHistoryTest {

    private static final LocalDateTime BASE = LocalDateTime.of(2026, 1, 1, 9, 0);
    private final EmailThread thread = new EmailThread(new User("me@test.com", "h", null), "Hi", "<r@test>");
    private final Participant ada = new Participant("ada@acme.com", "Ada Lovelace");
    private final List<Message> timeline = new ArrayList<>();

    private Message inbound(Participant from, String signature) {
        // The signature stands in for the body; changes() reads it back as HTML.
        Message m = new Message(thread, from, "Hi", signature, null, BASE.plusMinutes(timeline.size()));
        ReflectionTestUtils.setField(m, "id", (long) timeline.size() + 1);
        timeline.add(m);
        return m;
    }

    private Map<Long, List<SignatureChange>> changes() {
        return SignatureHistory.changes(timeline, m -> m.getBodyPlain().replace("\n", "<br>"));
    }

    @Test
    void reportsAPhoneThatReplacesAnEarlierOne() {
        inbound(ada, "Ada Lovelace\nHead of Research\nM: +44 7700 900123");
        Message second = inbound(ada, "Ada Lovelace\nHead of Research\nM: +44 7700 900456");

        assertThat(changes()).containsOnlyKeys(second.getId());
        assertThat(changes().get(second.getId())).containsExactly(new SignatureChange(
                SignatureChange.Field.PHONE, "+44 7700 900123", "+44 7700 900456"));
    }

    @Test
    void reportsTitleAndCompanyChangesButNotTheFirstSignature() {
        Message first = inbound(ada, "Ada Lovelace\nHead of Research, Engines Ltd");
        Message second = inbound(ada, "Ada Lovelace\nChief Scientist, Babbage Labs");

        var changes = changes();
        assertThat(changes).doesNotContainKey(first.getId());
        assertThat(changes.get(second.getId())).extracting(SignatureChange::field)
                .containsExactly(SignatureChange.Field.TITLE, SignatureChange.Field.COMPANY);
        assertThat(changes.get(second.getId()).get(0).describe("Ada Lovelace"))
                .isEqualTo("Ada Lovelace's job title changed");
    }

    @Test
    void aShortSignOffAndTheFullOneAgainDoNotFlap() {
        inbound(ada, "Ada Lovelace\nM: +44 7700 900123\nO: +44 20 7946 0000\nwww.engines.example");
        inbound(ada, "Ada Lovelace\nM: +44 7700 900123");
        inbound(ada, "Ada Lovelace\nM: +44 7700 900123\nO: +44 20 7946 0000\nhttps://engines.example/");
        inbound(ada, "");

        assertThat(changes()).isEmpty();
    }

    @Test
    void aFieldSeenForTheFirstTimeIsNotAChange() {
        inbound(ada, "Ada Lovelace\nM: +44 7700 900123");
        inbound(ada, "Ada Lovelace\nM: +44 7700 900123\nwww.engines.example");

        assertThat(changes()).isEmpty();
    }

    @Test
    void tracksEachSenderSeparatelyAndIgnoresOutboundMail() {
        Participant bob = new Participant("bob@acme.com", "Bob");
        inbound(ada, "Ada Lovelace\nM: +44 7700 900123");
        inbound(bob, "Bob\nM: +44 7700 900999");
        Message mine = inbound(new Participant("me@test.com", "Me"), "Me\nM: +44 7700 900111");
        mine.markOutbound();
        Message fromAda = inbound(ada, "Ada Lovelace\nM: +44 7700 900999");

        assertThat(changes()).containsOnlyKeys(fromAda.getId());
    }
}

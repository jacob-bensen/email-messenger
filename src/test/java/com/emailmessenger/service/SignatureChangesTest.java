package com.emailmessenger.service;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureChangesTest {

    private static final String WHO = "Ada Lovelace";

    private static SignatureCard card(String html) {
        return SignatureParser.parse(html, WHO, "ada@engines.example").orElseThrow();
    }

    private static List<ContactChange> compare(String before, String after) {
        return SignatureChanges.compare(card(before), card(after), WHO);
    }

    @Test
    void reportsALabeledPhoneThatWasReplaced() {
        List<ContactChange> changes = compare(
                "Ada Lovelace<br>M: +44 7700 900123<br>Office: (020) 7946 0958",
                "Ada Lovelace<br>M: +44 7700 900999<br>Office: (020) 7946 0958");

        assertThat(changes).containsExactly(new ContactChange("phone", "Mobile", "+44 7700 900123",
                "+44 7700 900999", "Ada Lovelace's mobile number changed to +44 7700 900999"));
    }

    @Test
    void reportsASingleUnlabeledPhoneThatWasReplaced() {
        List<ContactChange> changes = compare("Ada Lovelace<br>+1 555 010 0199", "Ada Lovelace<br>+1 555 010 0200");

        assertThat(changes).extracting(ContactChange::text)
                .containsExactly("Ada Lovelace's phone number changed to +1 555 010 0200");
    }

    @Test
    void reportsTitleAndCompanyChanges() {
        List<ContactChange> changes = compare(
                "Ada Lovelace<br>Head of Research<br>Analytical Engines Ltd",
                "Ada Lovelace<br>CTO<br>Difference Works Ltd");

        assertThat(changes).extracting(ContactChange::field, ContactChange::from, ContactChange::to)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("title", "Head of Research", "CTO"),
                        org.assertj.core.groups.Tuple.tuple("company", "Analytical Engines Ltd",
                                "Difference Works Ltd"));
        assertThat(changes.get(0).text()).isEqualTo("Ada Lovelace's job title changed to CTO");
    }

    @Test
    void ignoresDetailsThatOnlyAppearOrDisappear() {
        // A short reply signature drops the phone and company; the next full one brings them back.
        assertThat(compare("Ada Lovelace<br>CTO<br>Acme Ltd<br>M: +44 7700 900123", "Ada Lovelace<br>CTO"))
                .isEmpty();
        assertThat(compare("Ada Lovelace<br>CTO", "Ada Lovelace<br>CTO<br>Acme Ltd<br>M: +44 7700 900123"))
                .isEmpty();
    }

    @Test
    void ignoresReorderedNumbersAndCaseOnlyChanges() {
        assertThat(compare("Ada Lovelace<br>cto<br>M: +44 7700 900123<br>Office: (020) 7946 0958",
                "Ada Lovelace<br>CTO<br>Office: (020) 7946 0958<br>M: +44 7700 900123")).isEmpty();
    }

    @Test
    void doesNotGuessWhichOfSeveralUnlabeledPhonesChanged() {
        assertThat(compare("Ada Lovelace<br>+1 555 010 0199<br>+1 555 010 0198",
                "Ada Lovelace<br>+1 555 010 0200<br>+1 555 010 0198")).isEmpty();
    }

    @Test
    void comparesEachSenderWithTheirOwnPreviousSignatureAndSkipsUnsignedAndOwnMessages() {
        User owner = new User("me@test.com", "h", null);
        EmailThread t = new EmailThread(owner, "Hi", "<root@test>");
        Participant ada = new Participant("ada@engines.example", WHO);
        Participant bob = new Participant("bob@acme.com", "Bob");
        Participant me = new Participant("me@test.com", "Me");
        LocalDateTime at = LocalDateTime.of(2026, 1, 1, 9, 0);
        Message a1 = new Message(t, ada, "Hi", "x", null, at);
        Message b1 = new Message(t, bob, "Hi", "x", null, at.plusMinutes(1));
        Message a2 = new Message(t, ada, "Hi", "x", null, at.plusMinutes(2));
        Message mine = new Message(t, me, "Hi", "x", null, at.plusMinutes(3));
        mine.markOutbound();
        Message a3 = new Message(t, ada, "Hi", "x", null, at.plusMinutes(4));
        Map<Message, String> signatures = Map.of(
                a1, "Ada Lovelace<br>M: +44 7700 900123",
                b1, "Bob<br>M: +1 555 010 0199",
                a2, "",
                mine, "Me<br>M: +1 555 010 0100",
                a3, "Ada Lovelace<br>M: +44 7700 900999");

        Map<Message, List<ContactChange>> changes = SignatureChanges.detect(
                List.of(a1, b1, a2, mine, a3), signatures::get);

        assertThat(changes).containsOnlyKeys(a3);
        assertThat(changes.get(a3)).extracting(ContactChange::from).containsExactly("+44 7700 900123");
    }
}

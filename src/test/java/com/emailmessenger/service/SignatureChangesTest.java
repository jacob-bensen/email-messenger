package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureChangesTest {

    private final SignatureChanges tracker = new SignatureChanges();

    @Test
    void theFirstCardIsNeverAChange() {
        assertThat(tracker.next("ada@acme.com", card("Engineer", "Acme", "+1 555 0100 001"))).isEmpty();
    }

    @Test
    void reportsEachChangedFieldInOrder() {
        tracker.next("ada@acme.com", card("Engineer", "Acme", "+1 555 0100 001"));

        List<SignatureChange> changes = tracker.next("ada@acme.com", card("Director", "Globex", "+1 555 0100 002"));

        assertThat(changes).containsExactly(
                new SignatureChange(SignatureChange.Field.TITLE, "Engineer", "Director"),
                new SignatureChange(SignatureChange.Field.COMPANY, "Acme", "Globex"),
                new SignatureChange(SignatureChange.Field.PHONES, "+1 555 0100 001", "+1 555 0100 002"));
        assertThat(changes.get(2).describe("Ada")).isEqualTo(
                "Ada's phone number changed: +1 555 0100 001 → +1 555 0100 002");
    }

    @Test
    void aCardWithoutAFieldKeepsTheLastValueForIt() {
        tracker.next("ada@acme.com", card("Engineer", "Acme", "+1 555 0100 001"));

        assertThat(tracker.next("ada@acme.com", card(null, null, null))).isEmpty();
        assertThat(tracker.next("ada@acme.com", card("Engineer", "Acme", "+1 555 0100 001"))).isEmpty();
        assertThat(tracker.next("ada@acme.com", card(null, null, "+1 555 0100 009")))
                .extracting(SignatureChange::field).containsExactly(SignatureChange.Field.PHONES);
    }

    @Test
    void formattingOnlyDifferencesAreNotChanges() {
        tracker.next("ada@acme.com", card("Head of  Research", null, "+1 555 0100 001"));

        SignatureCard sameNumberWrittenDifferently = new SignatureCard("x", "head of research", null,
                List.of(new SignatureCard.Phone("Mobile", "+1 (555) 0100-001", "+15550100001")), List.of());
        assertThat(tracker.next("ada@acme.com", sameNumberWrittenDifferently)).isEmpty();
    }

    @Test
    void sendersAreTrackedSeparatelyIgnoringAddressCase() {
        tracker.next("ada@acme.com", card("Engineer", null, null));
        assertThat(tracker.next("bob@acme.com", card("Director", null, null))).isEmpty();
        assertThat(tracker.next("ADA@acme.com", card("Director", null, null)))
                .extracting(SignatureChange::before).containsExactly("Engineer");
    }

    private static SignatureCard card(String title, String company, String phone) {
        List<SignatureCard.Phone> phones = phone == null ? List.of()
                : List.of(new SignatureCard.Phone(null, phone, phone.replaceAll("[^+\\d]", "")));
        return new SignatureCard("text", title, company, phones, List.of());
    }
}

package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureHistoryTest {

    private static SignatureCard card(String title, String company, List<SignatureCard.Phone> phones,
                                      List<String> sites) {
        return new SignatureCard("text", title, company, phones, sites);
    }

    private static SignatureCard.Phone phone(String label, String number) {
        return new SignatureCard.Phone(label, number, number.replaceAll("[^+\\d]", ""));
    }

    @Test
    void theFirstCardIsNotAChange() {
        SignatureHistory history = new SignatureHistory();

        assertThat(history.next(card("CTO", "Acme", List.of(phone("Mobile", "+44 1111 111")),
                List.of("https://acme.example")))).isEmpty();
    }

    @Test
    void reportsAChangedTitleAndCompany() {
        SignatureHistory history = new SignatureHistory();
        history.next(card("Engineer", "Acme", List.of(), List.of()));

        assertThat(history.next(card("CTO", "Globex", List.of(), List.of()))).containsExactly(
                new SignatureChange(SignatureChange.Field.TITLE, null, "Engineer", "CTO"),
                new SignatureChange(SignatureChange.Field.COMPANY, null, "Acme", "Globex"));
    }

    @Test
    void ignoresCaseAndSpacingAndMissingFields() {
        SignatureHistory history = new SignatureHistory();
        history.next(card("Head of  Research", "Acme", List.of(phone("Mobile", "+44 1111 111")), List.of()));

        assertThat(history.next(card("head of research", null, List.of(), List.of()))).isEmpty();
    }

    @Test
    void aNewNumberWithAKnownLabelIsAChange() {
        SignatureHistory history = new SignatureHistory();
        history.next(card(null, null, List.of(phone("Mobile", "+44 1111 111")), List.of()));

        assertThat(history.next(card(null, null, List.of(phone("Mobile", "+44 2222 222")), List.of())))
                .containsExactly(new SignatureChange(SignatureChange.Field.PHONE, "Mobile",
                        "+44 1111 111", "+44 2222 222"));
        // The replaced number is forgotten; the new one is known.
        assertThat(history.next(card(null, null, List.of(phone("Mobile", "+44 2222 222")), List.of())))
                .isEmpty();
    }

    @Test
    void anUnlabelledOrNewlyLabelledNumberIsNew() {
        SignatureHistory history = new SignatureHistory();
        history.next(card(null, null, List.of(phone("Mobile", "+44 1111 111")), List.of()));

        assertThat(history.next(card(null, null,
                List.of(phone("Mobile", "+44 1111 111"), phone("Office", "020 7946 0958"),
                        phone(null, "555 0100 99")), List.of())))
                .containsExactly(
                        new SignatureChange(SignatureChange.Field.PHONE, "Office", null, "020 7946 0958"),
                        new SignatureChange(SignatureChange.Field.PHONE, null, null, "555 0100 99"));
    }

    @Test
    void reportsANewSiteOnlyOnce() {
        SignatureHistory history = new SignatureHistory();
        history.next(card(null, null, List.of(), List.of("https://acme.example")));

        assertThat(history.next(card(null, null, List.of(),
                List.of("http://ACME.example/", "https://blog.acme.example"))))
                .containsExactly(new SignatureChange(SignatureChange.Field.SITE, null, null,
                        "https://blog.acme.example"));
    }

    @Test
    void aTitleAfterNoneHasNoFrom() {
        SignatureHistory history = new SignatureHistory();
        history.next(card(null, "Acme", List.of(), List.of()));

        SignatureChange change = history.next(card("CTO", "Acme", List.of(), List.of())).get(0);
        assertThat(change).isEqualTo(new SignatureChange(SignatureChange.Field.TITLE, null, null, "CTO"));
        assertThat(change.summary()).isEqualTo("Title: CTO");
    }

    @Test
    void summariesReadAsTimelineNotes() {
        assertThat(new SignatureChange(SignatureChange.Field.PHONE, "Mobile", "1", "2").summary())
                .isEqualTo("Mobile changed: 1 → 2");
        assertThat(new SignatureChange(SignatureChange.Field.PHONE, null, null, "2").summary())
                .isEqualTo("New phone number: 2");
        assertThat(new SignatureChange(SignatureChange.Field.PHONE, "Office", null, "2").summary())
                .isEqualTo("New office number: 2");
        assertThat(new SignatureChange(SignatureChange.Field.SITE, null, null, "https://x").summary())
                .isEqualTo("New website: https://x");
    }
}

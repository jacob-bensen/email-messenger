package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureChangesTest {

    private static SignatureCard card(String title, String company, List<SignatureCard.Phone> phones,
                                      List<String> sites) {
        return new SignatureCard("text", title, company, phones, sites);
    }

    private static SignatureCard.Phone phone(String label, String number) {
        return new SignatureCard.Phone(label, number, number.replaceAll("[^+\\d]", ""));
    }

    @Test
    void identicalCardsProduceNothing() {
        SignatureCard a = card("Engineer", "Acme Ltd", List.of(phone("Mobile", "+44 7700 900123")),
                List.of("https://acme.example"));
        SignatureCard b = card("engineer ", "ACME  Ltd", List.of(phone(null, "+44 (7700) 900-123")),
                List.of("http://www.acme.example/"));

        assertThat(SignatureChanges.between(a, b)).isEmpty();
    }

    @Test
    void firstCardOrCardsWithoutDetailsProduceNothing() {
        SignatureCard full = card("Engineer", null, List.of(), List.of());
        SignatureCard bare = card(null, null, List.of(), List.of());

        assertThat(SignatureChanges.between(null, full)).isEmpty();
        assertThat(SignatureChanges.between(bare, full)).isEmpty();
        assertThat(SignatureChanges.between(full, bare)).isEmpty();
    }

    @Test
    void titleChangeAndCompanyAdded() {
        List<SignatureChange> changes = SignatureChanges.between(
                card("Engineer", null, List.of(), List.of()),
                card("Head of Research", "Analytical Engines Ltd", List.of(), List.of()));

        assertThat(changes).containsExactly(
                new SignatureChange("title", "Engineer", "Head of Research",
                        "Title changed: Engineer → Head of Research"),
                new SignatureChange("company", null, "Analytical Engines Ltd",
                        "Company added: Analytical Engines Ltd"));
    }

    @Test
    void droppedTitleIsNotReported() {
        assertThat(SignatureChanges.between(
                card("Engineer", "Acme", List.of(), List.of()),
                card(null, "Acme", List.of(), List.of()))).isEmpty();
    }

    @Test
    void phoneWithSameLabelIsChangedOtherwiseAdded() {
        List<SignatureChange> changes = SignatureChanges.between(
                card(null, null, List.of(phone("Mobile", "+44 7700 900123")), List.of()),
                card(null, null, List.of(phone("Mobile", "+44 7700 900456"), phone("Office", "020 7946 0000")),
                        List.of()));

        assertThat(changes).extracting(SignatureChange::text).containsExactly(
                "Mobile number changed: +44 7700 900123 → +44 7700 900456",
                "Office number added: 020 7946 0000");
        assertThat(changes.get(0).field()).isEqualTo("phone");
    }

    @Test
    void phoneRemovedOnlyWhileAnotherRemains() {
        SignatureCard two = card(null, null,
                List.of(phone("Mobile", "+44 7700 900123"), phone("Fax", "020 7946 0001")), List.of());
        SignatureCard one = card(null, null, List.of(phone("Mobile", "+44 7700 900123")), List.of());
        SignatureCard none = card("Engineer", null, List.of(), List.of());

        assertThat(SignatureChanges.between(two, one)).containsExactly(
                new SignatureChange("phone", "020 7946 0001", null, "Fax number removed: 020 7946 0001"));
        assertThat(SignatureChanges.between(card("Engineer", null, two.phones(), List.of()), none)).isEmpty();
    }

    @Test
    void unlabelledPhonesPairUpAndSitesAddAndRemove() {
        List<SignatureChange> changes = SignatureChanges.between(
                card(null, null, List.of(phone(null, "555 010 0001")),
                        List.of("https://old.example", "https://blog.example")),
                card(null, null, List.of(phone(null, "555 010 0002")),
                        List.of("https://blog.example", "https://new.example")));

        assertThat(changes).extracting(SignatureChange::text).containsExactly(
                "Phone number changed: 555 010 0001 → 555 010 0002",
                "Website added: https://new.example",
                "Website removed: https://old.example");
    }

    @Test
    void capsTheNumberOfChanges() {
        SignatureCard before = card("A", "B", List.of(), List.of("https://x.example"));
        SignatureCard after = card("C", "D", List.of(phone("Mobile", "555 010 0001"), phone("Office", "555 010 0002")),
                List.of("https://1.example", "https://2.example", "https://3.example"));

        assertThat(SignatureChanges.between(before, after)).hasSize(SignatureChanges.MAX_CHANGES);
    }
}

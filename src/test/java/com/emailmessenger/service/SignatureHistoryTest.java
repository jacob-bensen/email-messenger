package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureHistoryTest {

    private static SignatureCard card(String title, String company, List<String> phones, List<String> sites) {
        return new SignatureCard("text", title, company,
                phones.stream().map(n -> new SignatureCard.Phone(null, n, n.replaceAll("[^+\\d]", ""))).toList(),
                sites);
    }

    @Test
    void theFirstSignatureIsNeverAChange() {
        SignatureHistory history = new SignatureHistory("Ada");

        assertThat(history.next(card("CTO", "Acme", List.of("+1 555 0100 000"), List.of("https://acme.example"))))
                .isEmpty();
    }

    @Test
    void reportsANewPhoneNumberWithBothValues() {
        SignatureHistory history = new SignatureHistory("Ada Lovelace");
        history.next(card(null, null, List.of("+1 555 0100 000"), List.of()));

        SignatureChange change = history.next(card(null, null, List.of("+1 555 0199 000"), List.of())).orElseThrow();

        assertThat(change.summary()).isEqualTo("Ada Lovelace's phone number changed");
        assertThat(change.changes()).containsExactly(new SignatureChange.Field(
                SignatureChange.Kind.PHONE, "+1 555 0100 000", "+1 555 0199 000"));
    }

    @Test
    void namesEveryChangedFieldInContractOrder() {
        SignatureHistory history = new SignatureHistory("Ada");
        history.next(card("Engineer", "Acme", List.of("5550100000"), List.of("https://acme.example")));

        SignatureChange change = history.next(
                card("CTO", "Initech", List.of("5550100000"), List.of("https://www.initech.example/"))).orElseThrow();

        assertThat(change.summary()).isEqualTo("Ada's title, company and web site changed");
        assertThat(change.changes()).extracting(f -> f.kind().wireName())
                .containsExactly("title", "company", "site");
        assertThat(change.changes().get(0).from()).isEqualTo("Engineer");
        assertThat(change.changes().get(0).to()).isEqualTo("CTO");
    }

    @Test
    void omittedDetailsAndFirstAppearancesAreNotChanges() {
        SignatureHistory history = new SignatureHistory("Ada");
        history.next(card(null, "Acme", List.of("5550100000", "5550100001"), List.of()));

        // An abbreviated reply signature: one phone dropped, no company.
        assertThat(history.next(card(null, null, List.of("5550100000"), List.of()))).isEmpty();
        // A title and a site seen for the first time had nothing to change from.
        assertThat(history.next(card("CTO", "Acme", List.of("5550100001"), List.of("https://acme.example"))))
                .isEmpty();
    }

    @Test
    void returningToAnEarlierValueIsNotAChange() {
        SignatureHistory history = new SignatureHistory("Ada");
        history.next(card("CTO", null, List.of(), List.of("http://acme.example")));
        assertThat(history.next(card("Founder", null, List.of(), List.of()))).isPresent();

        assertThat(history.next(card("cto", null, List.of(), List.of("https://www.acme.example/")))).isEmpty();
    }

    @Test
    void changesAreKeyedByMessageId() {
        Map<Long, SignatureCard> cards = new LinkedHashMap<>();
        cards.put(10L, card("CTO", null, List.of(), List.of()));
        cards.put(11L, card("CTO", null, List.of(), List.of()));
        cards.put(12L, card("CEO", null, List.of(), List.of()));

        Map<Long, SignatureChange> changes = SignatureHistory.changes("Ada", cards);

        assertThat(changes).containsOnlyKeys(12L);
        assertThat(Optional.of(changes.get(12L)).map(SignatureChange::summary)).contains("Ada's title changed");
    }
}

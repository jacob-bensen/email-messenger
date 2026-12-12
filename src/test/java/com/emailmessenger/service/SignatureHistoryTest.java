package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureHistoryTest {

    private static SignatureCard card(String title, String company, List<String> tels, List<String> sites) {
        return new SignatureCard("text", title, company,
                tels.stream().map(t -> new SignatureCard.Phone(null, t.replace("+", "+ "), t)).toList(), sites);
    }

    private static SignatureHistory.Entry entry(long id, String sender, SignatureCard card) {
        return new SignatureHistory.Entry(id, sender, card);
    }

    @Test
    void firstSignatureIsTheBaselineNotAChange() {
        Map<Long, List<SignatureChange>> changes = SignatureHistory.changes(List.of(
                entry(1, "ada@acme.com", card("CTO", "Acme", List.of("+15550100"), List.of()))));

        assertThat(changes).isEmpty();
    }

    @Test
    void aDifferentPhoneIsReportedWithBeforeAndAfter() {
        Map<Long, List<SignatureChange>> changes = SignatureHistory.changes(List.of(
                entry(1, "ada@acme.com", card("CTO", "Acme", List.of("+15550100"), List.of())),
                entry(2, "ada@acme.com", card("CTO", "Acme", List.of("+15550100"), List.of())),
                entry(3, "ada@acme.com", card("CTO", "Acme", List.of("+15550199"), List.of()))));

        assertThat(changes).containsOnlyKeys(3L);
        assertThat(changes.get(3L)).containsExactly(
                new SignatureChange(SignatureChange.Field.PHONE, "+ 15550100", "+ 15550199"));
    }

    @Test
    void aMissingFieldIsNotAChangeAndTheLastKnownValueStays() {
        Map<Long, List<SignatureChange>> changes = SignatureHistory.changes(List.of(
                entry(1, "ada@acme.com", card("CTO", "Acme", List.of(), List.of())),
                entry(2, "ada@acme.com", card(null, null, List.of(), List.of("https://acme.example"))),
                entry(3, "ada@acme.com", card("CEO", "Acme", List.of(), List.of()))));

        assertThat(changes).containsOnlyKeys(3L);
        assertThat(changes.get(3L)).containsExactly(
                new SignatureChange(SignatureChange.Field.TITLE, "CTO", "CEO"));
    }

    @Test
    void caseSpacingOrderAndUrlFormAreNotChanges() {
        Map<Long, List<SignatureChange>> changes = SignatureHistory.changes(List.of(
                entry(1, "ada@acme.com", card("Head of  Sales", "Acme", List.of("+1555", "+1666"),
                        List.of("https://www.acme.example/"))),
                entry(2, "ADA@acme.com", card("head of sales", "ACME", List.of("+1666", "+1555"),
                        List.of("http://acme.example")))));

        assertThat(changes).isEmpty();
    }

    @Test
    void eachSenderHasTheirOwnHistory() {
        Map<Long, List<SignatureChange>> changes = SignatureHistory.changes(List.of(
                entry(1, "ada@acme.com", card(null, "Acme", List.of(), List.of())),
                entry(2, "bob@other.com", card(null, "Other Co", List.of(), List.of())),
                entry(3, "ada@acme.com", card(null, "Initech", List.of(), List.of()))));

        assertThat(changes).containsOnlyKeys(3L);
        assertThat(changes.get(3L)).containsExactly(
                new SignatureChange(SignatureChange.Field.COMPANY, "Acme", "Initech"));
    }

    @Test
    void severalFieldsChangingAtOnceAreListedInFieldOrder() {
        Map<Long, List<SignatureChange>> changes = SignatureHistory.changes(List.of(
                entry(1, "ada@acme.com", card("CTO", "Acme", List.of(), List.of("https://acme.example"))),
                entry(2, "ada@acme.com", card("CTO", "Initech", List.of(), List.of("https://initech.example")))));

        assertThat(changes.get(2L)).extracting(SignatureChange::field)
                .containsExactly(SignatureChange.Field.COMPANY, SignatureChange.Field.SITE);
    }
}

package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureHistoryTest {

    @Test
    void reportsAReplacedPhoneTitleAndCompany() {
        var changes = SignatureHistory.changes(List.of(
                entry(1L, "ada@x.com", card("Engineer", "Acme", List.of(phone("Mobile", "+1 555 0100", "+15550100")), List.of())),
                entry(2L, "ada@x.com", card("Director", "acme", List.of(phone("Mobile", "+1 555 0199", "+15550199")), List.of()))));

        assertThat(changes).containsOnlyKeys(2L);
        assertThat(changes.get(2L)).containsExactly(
                new SignatureChange("title", "Engineer", "Director"),
                new SignatureChange("phone", "+1 555 0100", "+1 555 0199"));
    }

    @Test
    void aShorterSignOffOrAnAddedNumberIsNotAChange() {
        var changes = SignatureHistory.changes(List.of(
                entry(1L, "ada@x.com", card("Engineer", "Acme", List.of(phone(null, "555 0100", "5550100")), List.of("https://a.example"))),
                entry(2L, "ada@x.com", card(null, null, List.of(), List.of())),
                entry(3L, "ada@x.com", card(null, "Acme", List.of(phone(null, "555 0100", "5550100"), phone("Fax", "555 0101", "5550101")), List.of("https://A.example/"))),
                entry(4L, "ada@x.com", card("Engineer", null, List.of(phone("Fax", "555 0101", "5550101")), List.of()))));

        assertThat(changes).isEmpty();
    }

    @Test
    void comparesWithTheLastKnownValueAcrossShortSignOffsAndPerSender() {
        var changes = SignatureHistory.changes(List.of(
                entry(1L, "ada@x.com", card(null, null, List.of(phone("Office", "555 0100", "5550100"), phone("Mobile", "555 0200", "5550200")), List.of())),
                entry(2L, "bob@x.com", card(null, null, List.of(phone(null, "555 0900", "5550900")), List.of())),
                entry(3L, "ada@x.com", card("Engineer", null, List.of(), List.of())),
                entry(4L, "ADA@x.com", card(null, null, List.of(phone("Mobile", "555 0222", "5550222"), phone("Office", "555 0100", "5550100")), List.of("https://new.example")))));

        assertThat(changes).isEqualTo(Map.of(4L, List.of(new SignatureChange("phone", "555 0200", "555 0222"))));
    }

    @Test
    void pairsByLabelBeforeOrder() {
        var changes = SignatureHistory.changes(List.of(
                entry(1L, "ada@x.com", card(null, null, List.of(phone("Office", "1110000", "1110000"), phone("Mobile", "2220000", "2220000")), List.of("https://old.example"))),
                entry(2L, "ada@x.com", card(null, null, List.of(phone("Mobile", "2229999", "2229999"), phone(null, "1119999", "1119999")), List.of("https://new.example")))));

        assertThat(changes.get(2L)).containsExactly(
                new SignatureChange("phone", "2220000", "2229999"),
                new SignatureChange("phone", "1110000", "1119999"),
                new SignatureChange("site", "https://old.example", "https://new.example"));
    }

    @Test
    void keepsReplacedValuesAsPastDetailsNewestFirstWithoutOnesThatCameBack() {
        var result = SignatureHistory.walk(List.of(
                entry(1L, "ada@x.com", card("Engineer", "Acme", List.of(phone("Mobile", "555 0100", "5550100")), List.of())),
                entry(2L, "ada@x.com", card("Lead", "Acme", List.of(phone("Mobile", "555-0200", "5550200")), List.of())),
                entry(3L, "ada@x.com", card("Director", "Globex", List.of(phone("Mobile", "555 0100", "5550100")), List.of())),
                entry(4L, "bob@x.com", card("Chef", null, List.of(), List.of()))));

        assertThat(result.pastFor("ADA@x.com", null)).containsExactly(
                new PastDetail("title", "Lead", LocalDateTime.of(2026, 12, 4, 9, 0)),
                new PastDetail("company", "Acme", LocalDateTime.of(2026, 12, 4, 9, 0)),
                new PastDetail("phone", "555-0200", LocalDateTime.of(2026, 12, 4, 9, 0)),
                new PastDetail("title", "Engineer", LocalDateTime.of(2026, 12, 3, 9, 0)));
        assertThat(result.pastFor("ada@x.com", card("Lead", null, List.of(phone(null, "555 0200", "5550200")), List.of())))
                .extracting(PastDetail::value).containsExactly("Acme", "Engineer");
        assertThat(result.pastFor("bob@x.com", null)).isEmpty();
    }

    private static SignatureHistory.Entry entry(Long id, String email, SignatureCard card) {
        return new SignatureHistory.Entry(id, LocalDateTime.of(2026, 12, 1, 9, 0).plusDays(id), email, card);
    }

    private static SignatureCard card(String title, String company, List<SignatureCard.Phone> phones, List<String> sites) {
        return new SignatureCard("text", title, company, phones, sites);
    }

    private static SignatureCard.Phone phone(String label, String number, String tel) {
        return new SignatureCard.Phone(label, number, tel);
    }
}

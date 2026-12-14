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
    void walksEntriesInSentOrderWhateverTheInputOrder() {
        var changes = SignatureHistory.changes(List.of(
                new SignatureHistory.Entry(9L, "ada@x.com", day(2), card("Director", null, List.of(), List.of())),
                new SignatureHistory.Entry(3L, "ada@x.com", day(1), card("Engineer", null, List.of(), List.of()))));

        assertThat(changes).isEqualTo(Map.of(9L, List.of(new SignatureChange("title", "Engineer", "Director"))));
    }

    @Test
    void pastDetailsAreReplacedValuesNewestFirstWithoutCurrentOnes() {
        var result = SignatureHistory.of(List.of(
                entry(1L, "ada@x.com", card("Engineer", null, List.of(phone("Mobile", "555 0100", "5550100")), List.of("https://old.example"))),
                entry(2L, "ada@x.com", card("Director", null, List.of(phone("Mobile", "555 0199", "5550199")), List.of("https://new.example"))),
                entry(3L, "ada@x.com", card("Engineer", null, List.of(), List.of())),
                entry(4L, "bob@x.com", card("Clerk", null, List.of(), List.of()))));

        assertThat(result.pastFor("ADA@x.com")).containsExactly(
                new SignatureHistory.PastDetail("title", "Director", day(3)),
                new SignatureHistory.PastDetail("phone", "555 0100", day(2)),
                new SignatureHistory.PastDetail("site", "https://old.example", day(2)));
        assertThat(result.pastFor("bob@x.com")).isEmpty();
        assertThat(result.pastFor("nobody@x.com")).isEmpty();
    }

    @Test
    void pastDetailsAreDeduplicatedAndCapped() {
        List<SignatureHistory.Entry> entries = new java.util.ArrayList<>();
        for (long i = 1; i <= 30; i++) {
            entries.add(entry(i, "ada@x.com", card(i % 2 == 0 ? "Even" : "Odd" + i, null, List.of(), List.of())));
        }
        var past = SignatureHistory.of(entries).pastFor("ada@x.com");

        assertThat(past).hasSize(SignatureHistory.MAX_PAST_DETAILS);
        assertThat(past.get(0)).isEqualTo(new SignatureHistory.PastDetail("title", "Odd29", day(30)));
        assertThat(past).extracting(SignatureHistory.PastDetail::value).doesNotHaveDuplicates().doesNotContain("Even");
    }

    private static SignatureHistory.Entry entry(Long id, String email, SignatureCard card) {
        return new SignatureHistory.Entry(id, email, day(id), card);
    }

    private static LocalDateTime day(long n) {
        return LocalDateTime.of(2026, 1, 1, 9, 0).plusDays(n);
    }

    private static SignatureCard card(String title, String company, List<SignatureCard.Phone> phones, List<String> sites) {
        return new SignatureCard("text", title, company, phones, sites);
    }

    private static SignatureCard.Phone phone(String label, String number, String tel) {
        return new SignatureCard.Phone(label, number, tel);
    }
}

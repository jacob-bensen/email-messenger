package com.emailmessenger.service;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ContactChangesTest {

    private static SignatureCard card(String title, String company, List<String> tels, List<String> sites) {
        return new SignatureCard("text", title, company,
                tels.stream().map(t -> new SignatureCard.Phone(null, t + " (as written)", t)).toList(), sites);
    }

    @Test
    void reportsAChangedPhoneWithOnlyTheDifferingNumbers() {
        List<ContactChange> changes = ContactChanges.between(
                card("CTO", "Acme", List.of("+111", "+222"), List.of()),
                card("CTO", "Acme", List.of("+333"), List.of()));

        assertThat(changes).containsExactly(new ContactChange(
                ContactChange.Field.PHONE, "+111 (as written), +222 (as written)", "+333 (as written)"));
    }

    @Test
    void aTrimmedOrExtendedSignatureIsNotAChange() {
        // Dropped number, missing title, added site: all subsets or absences.
        assertThat(ContactChanges.between(
                card("CTO", "Acme", List.of("+111", "+222"), List.of("https://acme.example")),
                card(null, "Acme", List.of("+111"), List.of("https://acme.example", "https://blog.example"))))
                .isEmpty();
    }

    @Test
    void titleAndCompanyCompareIgnoringCaseAndSpacing() {
        assertThat(ContactChanges.between(card("Head  of Sales", "Acme", List.of(), List.of()),
                card("head of sales", "ACME", List.of(), List.of()))).isEmpty();

        assertThat(ContactChanges.between(card("Engineer", "Acme", List.of(), List.of()),
                card("Engineering Manager", "Globex", List.of(), List.of())))
                .containsExactly(
                        new ContactChange(ContactChange.Field.TITLE, "Engineer", "Engineering Manager"),
                        new ContactChange(ContactChange.Field.COMPANY, "Acme", "Globex"));
    }

    @Test
    void sitesCompareWithoutSchemeOrWww() {
        assertThat(ContactChanges.between(card(null, null, List.of(), List.of("https://www.acme.example/")),
                card(null, null, List.of(), List.of("http://acme.example")))).isEmpty();
        assertThat(ContactChanges.between(card(null, null, List.of(), List.of("https://acme.example")),
                card(null, null, List.of(), List.of("https://globex.example"))))
                .containsExactly(new ContactChange(ContactChange.Field.SITE,
                        "https://acme.example", "https://globex.example"));
    }

    @Test
    void detectComparesEachSenderWithTheirOwnPreviousCard() {
        Map<Long, List<ContactChange>> changes = ContactChanges.detect(List.of(
                new ContactChanges.Signed(1L, "ada@acme.com", card("CTO", null, List.of("+111"), List.of())),
                new ContactChanges.Signed(2L, "bob@acme.com", card("CFO", null, List.of("+999"), List.of())),
                new ContactChanges.Signed(3L, "ADA@acme.com", card("CTO", null, List.of("+222"), List.of())),
                new ContactChanges.Signed(4L, "bob@acme.com", card("CFO", null, List.of("+999"), List.of()))));

        assertThat(changes).containsOnlyKeys(3L);
        assertThat(changes.get(3L)).extracting(ContactChange::field).containsExactly(ContactChange.Field.PHONE);
    }

    @Test
    void aSignatureWithoutDetailsNeitherChangesNorResetsTheBaseline() {
        Map<Long, List<ContactChange>> changes = ContactChanges.detect(List.of(
                new ContactChanges.Signed(1L, "ada@acme.com", card("CTO", null, List.of("+111"), List.of())),
                new ContactChanges.Signed(2L, "ada@acme.com", card(null, null, List.of(), List.of())),
                new ContactChanges.Signed(3L, "ada@acme.com", card("CEO", null, List.of("+111"), List.of()))));

        assertThat(changes).containsOnlyKeys(3L);
        assertThat(changes.get(3L)).containsExactly(
                new ContactChange(ContactChange.Field.TITLE, "CTO", "CEO"));
    }
}

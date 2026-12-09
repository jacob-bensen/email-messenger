package com.emailmessenger.service;

import com.emailmessenger.service.SignatureChange.Field;
import com.emailmessenger.service.SignatureChange.Kind;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureChangesTest {

    private static SignatureCard card(String title, String company, List<SignatureCard.Phone> phones,
                                      List<String> sites) {
        return new SignatureCard("text", title, company, phones, sites);
    }

    private static SignatureCard.Phone phone(String label, String number) {
        return new SignatureCard.Phone(label, number, number.replaceAll("[^0-9+]", ""));
    }

    @Test
    void identicalCardsHaveNoChanges() {
        SignatureCard a = card("CTO", "Acme", List.of(phone("Mobile", "+1 555 0100")), List.of("https://acme.example"));
        SignatureCard b = card("cto ", "ACME", List.of(phone("Mobile", "+1 555 0100")), List.of("https://ACME.example/"));

        assertThat(SignatureChanges.diff(a, b)).isEmpty();
    }

    @Test
    void reportsTitleCompanyPhoneAndSiteChangesInOrder() {
        SignatureCard a = card("Engineer", "Acme", List.of(phone("Mobile", "+1 555 0100"), phone("Fax", "+1 555 0999")),
                List.of("https://acme.example"));
        SignatureCard b = card("CTO", "Globex", List.of(phone("Mobile", "+1 555 0200"), phone(null, "+1 555 0300")),
                List.of("https://globex.example"));

        assertThat(SignatureChanges.diff(a, b)).containsExactly(
                new SignatureChange(Field.TITLE, Kind.CHANGED, null, "Engineer", "CTO"),
                new SignatureChange(Field.COMPANY, Kind.CHANGED, null, "Acme", "Globex"),
                new SignatureChange(Field.PHONE, Kind.CHANGED, "Mobile", "+1 555 0100", "+1 555 0200"),
                new SignatureChange(Field.PHONE, Kind.ADDED, null, null, "+1 555 0300"),
                new SignatureChange(Field.PHONE, Kind.REMOVED, "Fax", "+1 555 0999", null),
                new SignatureChange(Field.SITE, Kind.ADDED, null, null, "https://globex.example"),
                new SignatureChange(Field.SITE, Kind.REMOVED, null, "https://acme.example", null));
    }

    @Test
    void onlyRemovalsAreAShortenedSignOffNotNews() {
        SignatureCard full = card("CTO", "Acme", List.of(phone("Mobile", "+1 555 0100")), List.of());
        SignatureCard shortened = card(null, "Acme", List.of(), List.of());

        assertThat(SignatureChanges.diff(full, shortened)).isEmpty();
    }

    @Test
    void walkerKeepsTheFullerBaselineAcrossAShortenedSignOff() {
        SignatureChanges.Walker walker = new SignatureChanges.Walker();
        SignatureCard full = card("CTO", "Acme", List.of(phone("Mobile", "+1 555 0100")), List.of());

        assertThat(walker.next("Ada@x.com", full)).isEmpty();
        assertThat(walker.next("ada@x.com", card(null, "Acme", List.of(), List.of()))).isEmpty();
        assertThat(walker.next("ada@x.com", card("CEO", "Acme", List.of(phone("Mobile", "+1 555 0100")), List.of())))
                .containsExactly(new SignatureChange(Field.TITLE, Kind.CHANGED, null, "CTO", "CEO"));
        // Another sender starts their own baseline.
        assertThat(walker.next("bob@x.com", card("CFO", null, List.of(), List.of()))).isEmpty();
    }

    @Test
    void summariesReadAsTimelineNotes() {
        assertThat(new SignatureChange(Field.PHONE, Kind.CHANGED, "Mobile", "1", "2").summary())
                .isEqualTo("Mobile number changed: 1 → 2");
        assertThat(new SignatureChange(Field.PHONE, Kind.ADDED, null, null, "3").summary())
                .isEqualTo("New phone number: 3");
        assertThat(new SignatureChange(Field.TITLE, Kind.REMOVED, null, "CTO", null).summary())
                .isEqualTo("Title removed: CTO");
        assertThat(new SignatureChange(Field.SITE, Kind.ADDED, null, null, "https://a.example").summary())
                .isEqualTo("New website: https://a.example");
    }
}

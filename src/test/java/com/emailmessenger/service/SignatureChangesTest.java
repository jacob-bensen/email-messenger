package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureChangesTest {

    private static SignatureCard card(String title, String company, SignatureCard.Phone... phones) {
        return new SignatureCard("text", title, company, List.of(phones), List.of());
    }

    private static SignatureCard.Phone phone(String label, String number, String tel) {
        return new SignatureCard.Phone(label, number, tel);
    }

    @Test
    void reportsAReplacedTitleCompanyAndPhone() {
        List<SignatureChange> changes = SignatureChanges.between(
                card("Head of Research", "Engines Ltd", phone("Mobile", "+44 7700 900123", "+447700900123")),
                card("CTO", "Babbage & Co", phone("Mobile", "+44 7700 900999", "+447700900999")));

        assertThat(changes).extracting(SignatureChange::text).containsExactly(
                "New title: CTO (was Head of Research)",
                "New company: Babbage & Co (was Engines Ltd)",
                "New mobile number: +44 7700 900999 (was +44 7700 900123)");
        assertThat(changes.get(2).label()).isEqualTo("Mobile");
        assertThat(changes.get(0).label()).isNull();
    }

    @Test
    void ignoresFieldsThatAppearOrDisappearAndCaseOnlyChanges() {
        assertThat(SignatureChanges.between(
                card("CTO", null, phone("Mobile", "1", "5550100199")),
                card("cto", "Acme", phone("Office", "2", "5550100200")))).isEmpty();
        assertThat(SignatureChanges.between(card("CTO", "Acme"), card(null, null))).isEmpty();
    }

    @Test
    void phonesCompareByTelNotFormatting() {
        assertThat(SignatureChanges.between(
                card(null, null, phone(null, "555-010-0199", "5550100199")),
                card(null, null, phone(null, "(555) 010 0199", "5550100199")))).isEmpty();
        assertThat(SignatureChanges.between(
                card(null, null, phone(null, "555-010-0199", "5550100199")),
                card(null, null, phone(null, "555-010-0100", "5550100100"))))
                .extracting(SignatureChange::text)
                .containsExactly("New phone number: 555-010-0100 (was 555-010-0199)");
    }

    @Test
    void skipsALabelUsedTwiceOnACard() {
        assertThat(SignatureChanges.between(
                card(null, null, phone("Office", "1", "5550100001"), phone("Office", "2", "5550100002")),
                card(null, null, phone("Office", "3", "5550100003")))).isEmpty();
    }
}

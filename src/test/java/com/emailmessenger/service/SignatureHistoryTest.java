package com.emailmessenger.service;

import org.junit.jupiter.api.Test;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureHistoryTest {

    private static SignatureCard card(String title, String company, SignatureCard.Phone... phones) {
        return new SignatureCard("text", title, company, List.of(phones), List.of());
    }

    private static SignatureCard.Phone phone(String label, String number) {
        return new SignatureCard.Phone(label, number, number.replaceAll("[^0-9+]", ""));
    }

    @Test
    void firstSignatureIsNeverAChange() {
        SignatureHistory history = new SignatureHistory();

        assertThat(history.observe(card("CTO", "Acme", phone("Mobile", "+1 555 0100")))).isEmpty();
    }

    @Test
    void reportsAReplacedPhoneUnderTheSameLabel() {
        SignatureHistory history = new SignatureHistory();
        history.observe(card(null, null, phone("Mobile", "+1 555 0100"), phone("Office", "+1 555 0200")));

        List<SignatureChange> changes = history.observe(card(null, null,
                phone("mobile", "+1 555 0199"), phone("Office", "+1 (555) 0200")));

        assertThat(changes).containsExactly(new SignatureChange(
                SignatureChange.Field.PHONE, "mobile", "+1 555 0100", "+1 555 0199"));
        assertThat(changes.get(0).text()).isEqualTo("mobile number changed: +1 555 0100 → +1 555 0199");
    }

    @Test
    void reportsTitleAndCompanyChangesButIgnoresCaseAndSpacing() {
        SignatureHistory history = new SignatureHistory();
        history.observe(card("Engineer", "Acme"));

        assertThat(history.observe(card(" engineer ", "ACME"))).isEmpty();
        assertThat(history.observe(card("Head of Research", "Analytical Engines")))
                .extracting(SignatureChange::text)
                .containsExactly("Title changed: Engineer → Head of Research",
                        "Company changed: Acme → Analytical Engines");
    }

    @Test
    void aShortSignatureInBetweenChangesNothingAndKeepsTheKnownValues() {
        SignatureHistory history = new SignatureHistory();
        history.observe(card("CTO", "Acme", phone(null, "+1 555 0100")));

        assertThat(history.observe(card(null, null))).isEmpty();
        assertThat(history.observe(card(null, "Acme"))).isEmpty();
        assertThat(history.observe(card("CEO", null, phone(null, "+1 555 0177"))))
                .extracting(SignatureChange::text)
                .containsExactly("Title changed: CTO → CEO", "Phone number changed: +1 555 0100 → +1 555 0177");
    }

    @Test
    void aNewLabelIsNotAChangeAndARepeatedLabelIsIgnored() {
        SignatureHistory history = new SignatureHistory();
        history.observe(card(null, null, phone("Mobile", "+1 555 0100")));

        assertThat(history.observe(card(null, null,
                phone("Mobile", "+1 555 0101"), phone("Mobile", "+1 555 0102"), phone("Fax", "+1 555 0300"))))
                .isEmpty();
        assertThat(history.observe(card(null, null, phone("Mobile", "+1 555 0199"))))
                .extracting(SignatureChange::text)
                .containsExactly("Mobile number changed: +1 555 0100 → +1 555 0199");
    }
}

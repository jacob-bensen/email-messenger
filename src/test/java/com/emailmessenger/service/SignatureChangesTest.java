package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureChangesTest {

    private static SignatureCard card(String title, String company, String... numbers) {
        List<SignatureCard.Phone> phones = java.util.Arrays.stream(numbers)
                .map(n -> new SignatureCard.Phone(null, n, n.replaceAll("[^+\\d]", "")))
                .toList();
        return new SignatureCard("text", title, company, phones, List.of());
    }

    private static SignatureChange change(SignatureChange.Field field, String before, String after) {
        return new SignatureChange(field, before, after);
    }

    @Test
    void theFirstCardReportsNothing() {
        assertThat(new SignatureChanges().next(card("CTO", "Acme", "+1 555 0100"))).isEmpty();
    }

    @Test
    void reportsATitleCompanyAndPhoneThatChanged() {
        SignatureChanges changes = new SignatureChanges();
        changes.next(card("Engineer", "Acme", "+1 555 0100"));

        assertThat(changes.next(card("CTO", "Globex", "+1 555 0199"))).containsExactly(
                change(SignatureChange.Field.TITLE, "Engineer", "CTO"),
                change(SignatureChange.Field.COMPANY, "Acme", "Globex"),
                change(SignatureChange.Field.PHONE, "+1 555 0100", "+1 555 0199"));
    }

    @Test
    void ignoresCaseSpacingAndTheSameNumberWrittenDifferently() {
        SignatureChanges changes = new SignatureChanges();
        changes.next(card("Head of  Sales", "Acme", "+1 555 0100"));

        assertThat(changes.next(card("head of sales", "ACME", "+1 (555) 0100"))).isEmpty();
    }

    @Test
    void aMissingFieldIsNotARemovalAndLaterCardsCompareWithTheLastKnownValue() {
        SignatureChanges changes = new SignatureChanges();
        changes.next(card("Engineer", "Acme", "+1 555 0100"));

        assertThat(changes.next(card(null, null))).isEmpty();
        assertThat(changes.next(card("CTO", null))).containsExactly(
                change(SignatureChange.Field.TITLE, "Engineer", "CTO"));
        assertThat(changes.next(card("CTO", "Acme", "+1 555 0100"))).isEmpty();
    }

    @Test
    void anExtraNumberIsAnAdditionAndADroppedOneIsSilent() {
        SignatureChanges changes = new SignatureChanges();
        changes.next(card(null, null, "+1 555 0100"));

        assertThat(changes.next(card(null, null, "+1 555 0100", "+1 555 0200"))).containsExactly(
                change(SignatureChange.Field.PHONE, null, "+1 555 0200"));
        assertThat(changes.next(card(null, null, "+1 555 0200"))).isEmpty();
    }

    @Test
    void describesAChangeAndAnAddition() {
        assertThat(change(SignatureChange.Field.PHONE, "+1 555 0100", "+1 555 0199").describe("Ada"))
                .isEqualTo("Ada's phone number changed: +1 555 0100 → +1 555 0199");
        assertThat(change(SignatureChange.Field.PHONE, null, "+1 555 0199").describe("Ada"))
                .isEqualTo("Ada added a phone number: +1 555 0199");
        assertThat(change(SignatureChange.Field.TITLE, "Engineer", "CTO").describe("Ada"))
                .isEqualTo("Ada's title changed: Engineer → CTO");
        assertThat(SignatureChange.Field.COMPANY.apiName()).isEqualTo("company");
    }
}

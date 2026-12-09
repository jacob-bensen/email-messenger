package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureHistoryTest {

    private final SignatureHistory history = new SignatureHistory();

    private static SignatureCard card(String title, String company, String... numbers) {
        List<SignatureCard.Phone> phones = java.util.Arrays.stream(numbers)
                .map(n -> new SignatureCard.Phone(null, n, n.replaceAll("[^+\\d]", "")))
                .toList();
        return new SignatureCard("text", title, company, phones, List.of());
    }

    @Test
    void firstCardIsNeverAChange() {
        assertThat(history.next("ada@x.com", card("CTO", "Acme", "+1 555 0100 01"))).isEmpty();
    }

    @Test
    void changedTitleAndCompanyAreReportedWithThePreviousValue() {
        history.next("ada@x.com", card("Engineer", "Acme"));

        assertThat(history.next("ada@x.com", card("CTO", "Globex")))
                .containsExactly(new SignatureChange("title", "Engineer", "CTO"),
                        new SignatureChange("company", "Acme", "Globex"));
    }

    @Test
    void caseAndMissingFieldsAreNotChanges() {
        history.next("ada@x.com", card("CTO", "Acme", "+1 555 0100 01"));
        // A short mobile sign-off drops everything; the next full one is unchanged.
        assertThat(history.next("ada@x.com", card(null, null))).isEmpty();
        assertThat(history.next("ada@x.com", card("cto ", "ACME", "+1 555 0100 01"))).isEmpty();
    }

    @Test
    void aNewPhoneIsReportedAgainstTheLastCardWithPhones() {
        history.next("ada@x.com", card(null, null, "+1 555 0100 01", "+1 555 0100 02"));
        history.next("ada@x.com", card(null, null));

        assertThat(history.next("ada@x.com", card(null, null, "+1 555 0100 02", "+1 555 0100 09")))
                .containsExactly(new SignatureChange("phone", "+1 555 0100 01, +1 555 0100 02", "+1 555 0100 09"));
        // Going back to a number seen before is not news.
        assertThat(history.next("ada@x.com", card(null, null, "+1 555 0100 01"))).isEmpty();
    }

    @Test
    void firstPhoneIsNotAChange() {
        history.next("ada@x.com", card("CTO", null));
        assertThat(history.next("ada@x.com", card("CTO", null, "+1 555 0100 01"))).isEmpty();
    }

    @Test
    void sendersAreTrackedSeparately() {
        history.next("ada@x.com", card("CTO", null));
        assertThat(history.next("bob@x.com", card("Engineer", null))).isEmpty();
        assertThat(history.next("ADA@x.com", card("CEO", null)))
                .containsExactly(new SignatureChange("title", "CTO", "CEO"));
    }

    @Test
    void noteWordsEachFieldAsTheContractSays() {
        assertThat(new SignatureChange("title", "Engineer", "CTO").note()).isEqualTo("New title: CTO (was Engineer)");
        assertThat(new SignatureChange("company", "Acme", "Globex").note()).isEqualTo("Now at Globex (was Acme)");
        assertThat(new SignatureChange("phone", "+1 1", "+1 2").note()).isEqualTo("New phone number: +1 2 (was +1 1)");
    }
}

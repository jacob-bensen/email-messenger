package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureChangesTest {

    private static SignatureCard card(String title, String company, SignatureCard.Phone... phones) {
        return new SignatureCard("text", title, company, List.of(phones), List.of());
    }

    private static SignatureCard.Phone phone(String number, String tel) {
        return new SignatureCard.Phone(null, number, tel);
    }

    @Test
    void replacedValuesAreChangesInTitleCompanyPhoneOrder() {
        SignatureCard before = card("Engineer", "Acme", phone("555-1000", "5551000"));
        SignatureCard after = card("Lead Engineer", "Globex", phone("555-2000", "5552000"));

        assertThat(SignatureChanges.between(before, after)).containsExactly(
                new SignatureChange("title", "Engineer", "Lead Engineer"),
                new SignatureChange("company", "Acme", "Globex"),
                new SignatureChange("phone", "555-1000", "555-2000"));
    }

    @Test
    void sameValuesWrittenDifferentlyAreNoChange() {
        SignatureCard before = card("Head of  Sales", "ACME", phone("+1 555 010 0199", "+15550100199"));
        SignatureCard after = card("head of sales", "Acme", phone("+1 (555) 010-0199", "+15550100199"));

        assertThat(SignatureChanges.between(before, after)).isEmpty();
    }

    @Test
    void valuesThatAppearOrDisappearAreNoChange() {
        SignatureCard full = card("CTO", "Acme", phone("555-1000", "5551000"));
        SignatureCard bare = card(null, null);

        assertThat(SignatureChanges.between(full, bare)).isEmpty();
        assertThat(SignatureChanges.between(bare, full)).isEmpty();
    }

    @Test
    void anAddedSecondPhoneChangesTheSetAndListsEveryNumber() {
        SignatureCard before = card(null, null, phone("555-1000", "5551000"));
        SignatureCard after = card(null, null, phone("555-1000", "5551000"), phone("555-3000", "5553000"));

        assertThat(SignatureChanges.between(before, after)).containsExactly(
                new SignatureChange("phone", "555-1000", "555-1000, 555-3000"));
    }

    @Test
    void noPreviousCardMeansNoChanges() {
        assertThat(SignatureChanges.between(null, card("CTO", "Acme"))).isEmpty();
    }

    @Test
    void fieldLabelsReadAsTimelineText() {
        assertThat(new SignatureChange("title", "a", "b").fieldLabel()).isEqualTo("job title");
        assertThat(new SignatureChange("phone", "a", "b").fieldLabel()).isEqualTo("phone number");
        assertThat(new SignatureChange("company", "a", "b").fieldLabel()).isEqualTo("company");
    }
}

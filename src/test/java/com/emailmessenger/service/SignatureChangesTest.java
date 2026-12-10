package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureChangesTest {

    private static SignatureCard card(String title, String company, List<SignatureCard.Phone> phones,
                                      List<String> sites) {
        return new SignatureCard("text", title, company, phones, sites);
    }

    private static SignatureCard.Phone phone(String label, String number) {
        String tel = (number.startsWith("+") ? "+" : "") + number.replaceAll("\\D", "");
        return new SignatureCard.Phone(label, number, tel);
    }

    @Test
    void identicalCardsHaveNoChanges() {
        SignatureCard a = card("CTO", "Acme Ltd", List.of(phone("Mobile", "+44 7700 900123")),
                List.of("https://acme.example"));
        assertThat(SignatureChanges.between(a, a)).isEmpty();
    }

    @Test
    void newAndChangedTitleAndCompany() {
        SignatureCard before = card("Engineer", null, List.of(), List.of());
        SignatureCard after = card("CTO", "Acme Ltd", List.of(), List.of());

        assertThat(SignatureChanges.between(before, after)).containsExactly(
                new SignatureChange("title", null, "Engineer", "CTO"),
                new SignatureChange("company", null, null, "Acme Ltd"));
    }

    @Test
    void caseOnlyDifferencesAndMissingFieldsAreNotChanges() {
        SignatureCard before = card("CTO", "Acme Ltd", List.of(phone(null, "555 010 0199")),
                List.of("https://acme.example"));
        SignatureCard after = card("cto", null, List.of(), List.of());

        assertThat(SignatureChanges.between(before, after)).isEmpty();
    }

    @Test
    void phoneWithSameLabelIsAReplacement() {
        SignatureCard before = card(null, null,
                List.of(phone("Office", "+1 555 010 0100"), phone("Mobile", "+44 7700 900123")), List.of());
        SignatureCard after = card(null, null,
                List.of(phone("Office", "+1 555 010 0100"), phone("Mobile", "+44 7700 900999")), List.of());

        assertThat(SignatureChanges.between(before, after)).containsExactly(
                new SignatureChange("phone", "Mobile", "+44 7700 900123", "+44 7700 900999"));
    }

    @Test
    void sameNumberWrittenDifferentlyIsNotAChange() {
        SignatureCard before = card(null, null, List.of(phone("M", "+44 7700 900123")), List.of());
        SignatureCard after = card(null, null, List.of(phone("Mobile", "07700 900123")), List.of());

        assertThat(SignatureChanges.between(before, after)).isEmpty();
    }

    @Test
    void extraPhoneIsNew() {
        SignatureCard before = card(null, null, List.of(phone(null, "+1 555 010 0100")), List.of());
        SignatureCard after = card(null, null,
                List.of(phone(null, "+1 555 010 0100"), phone("Fax", "+1 555 010 0101")), List.of());

        List<SignatureChange> changes = SignatureChanges.between(before, after);
        assertThat(changes).containsExactly(new SignatureChange("phone", "Fax", null, "+1 555 010 0101"));
        assertThat(changes.get(0).summary()).isEqualTo("New fax number: +1 555 010 0101");
    }

    @Test
    void oneUnlabelledNumberSwappedForAnotherIsAReplacement() {
        SignatureCard before = card(null, null, List.of(phone(null, "+1 555 010 0100")), List.of());
        SignatureCard after = card(null, null, List.of(phone(null, "+1 555 010 0177")), List.of());

        List<SignatureChange> changes = SignatureChanges.between(before, after);
        assertThat(changes).containsExactly(
                new SignatureChange("phone", null, "+1 555 010 0100", "+1 555 010 0177"));
        assertThat(changes.get(0).summary())
                .isEqualTo("Phone number changed: +1 555 010 0100 → +1 555 010 0177");
    }

    @Test
    void sitesCompareWithoutSchemeWwwOrTrailingSlash() {
        SignatureCard before = card(null, null, List.of(), List.of("https://www.acme.example/"));
        SignatureCard same = card(null, null, List.of(), List.of("http://acme.example"));
        SignatureCard moved = card(null, null, List.of(), List.of("https://acme.io"));

        assertThat(SignatureChanges.between(before, same)).isEmpty();
        assertThat(SignatureChanges.between(before, moved)).containsExactly(
                new SignatureChange("site", null, "https://www.acme.example/", "https://acme.io"));
    }

    @Test
    void knownKeepsValuesAShortSignatureLeftOutButDropsReplacedOnes() {
        SignatureCard full = card("CTO", "Acme Ltd", List.of(phone("Mobile", "+44 7700 900123")),
                List.of("https://acme.example"));
        SignatureCard shorter = card(null, null, List.of(phone("Office", "+1 555 010 0100")), List.of());

        SignatureCard known = SignatureChanges.known(full, shorter, SignatureChanges.between(full, shorter));

        assertThat(known.title()).isEqualTo("CTO");
        assertThat(known.company()).isEqualTo("Acme Ltd");
        assertThat(known.phones()).extracting(SignatureCard.Phone::number)
                .containsExactly("+1 555 010 0100", "+44 7700 900123");
        assertThat(known.sites()).containsExactly("https://acme.example");

        SignatureCard newMobile = card(null, null, List.of(phone("Mobile", "+44 7700 900999")), List.of());
        SignatureCard afterSwap = SignatureChanges.known(known, newMobile,
                SignatureChanges.between(known, newMobile));
        assertThat(afterSwap.phones()).extracting(SignatureCard.Phone::number)
                .containsExactly("+44 7700 900999", "+1 555 010 0100");
    }

    @Test
    void summariesReadAsSentences() {
        assertThat(new SignatureChange("title", null, "Engineer", "CTO").summary())
                .isEqualTo("Title changed: Engineer → CTO");
        assertThat(new SignatureChange("company", null, null, "Acme Ltd").summary())
                .isEqualTo("New company: Acme Ltd");
        assertThat(new SignatureChange("site", null, null, "https://acme.io").summary())
                .isEqualTo("New website: https://acme.io");
        assertThat(new SignatureChange("phone", "Mobile", "1", "2").summary())
                .isEqualTo("Mobile number changed: 1 → 2");
    }
}

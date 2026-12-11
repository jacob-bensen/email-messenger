package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureChangesTest {

    private static SignatureCard card(String title, String company, List<SignatureCard.Phone> phones,
                                      List<String> sites) {
        return new SignatureCard("sig", title, company, phones, sites);
    }

    private static SignatureCard.Phone phone(String label, String number) {
        return new SignatureCard.Phone(label, number, number.replaceAll("[^+\\d]", ""));
    }

    private static SignatureChanges.Signed<Integer> signed(int key, String email, SignatureCard card) {
        return new SignatureChanges.Signed<>(key, email, card);
    }

    @Test
    void firstSignatureIsTheBaselineNotAChange() {
        Map<Integer, List<SignatureChange>> out = SignatureChanges.compute(List.of(
                signed(1, "ada@acme.com", card("Engineer", "Acme Ltd",
                        List.of(phone("Mobile", "+44 7700 900123")), List.of("https://acme.example")))));

        assertThat(out).isEmpty();
    }

    @Test
    void reportsAChangedMobileNumberTitleAndCompany() {
        Map<Integer, List<SignatureChange>> out = SignatureChanges.compute(List.of(
                signed(1, "ada@acme.com", card("Engineer", "Acme Ltd",
                        List.of(phone("Mobile", "+44 7700 900123")), List.of())),
                signed(2, "Ada@Acme.com", card("Head of Research", "Engines Ltd",
                        List.of(phone("Mobile", "+44 7700 900456")), List.of()))));

        assertThat(out.get(2)).extracting(SignatureChange::text).containsExactly(
                "Title changed to Head of Research",
                "Company changed to Engines Ltd",
                "Mobile number changed to +44 7700 900456");
        SignatureChange mobile = out.get(2).get(2);
        assertThat(mobile.field()).isEqualTo("phone");
        assertThat(mobile.label()).isEqualTo("Mobile");
        assertThat(mobile.from()).isEqualTo("+44 7700 900123");
        assertThat(mobile.to()).isEqualTo("+44 7700 900456");
    }

    @Test
    void aNewLabelOrAnExtraNumberIsNewNotAChange() {
        Map<Integer, List<SignatureChange>> out = SignatureChanges.compute(List.of(
                signed(1, "ada@acme.com", card(null, null, List.of(phone("Mobile", "+44 7700 900123")), List.of())),
                signed(2, "ada@acme.com", card(null, null,
                        List.of(phone("Mobile", "+44 7700 900123"), phone("Office", "+44 20 7946 0000"),
                                phone("Mobile", "+44 7700 900999")), List.of()))));

        assertThat(out.get(2)).extracting(SignatureChange::text).containsExactly(
                "New office number: +44 20 7946 0000",
                "New mobile number: +44 7700 900999");
        assertThat(out.get(2)).allSatisfy(c -> assertThat(c.from()).isNull());
    }

    @Test
    void aShortSignatureBetweenFullOnesSaysNothing() {
        SignatureCard full = card("Engineer", "Acme Ltd",
                List.of(phone("Mobile", "+44 7700 900123")), List.of("https://www.acme.example/"));
        SignatureCard shortSig = card(null, null, List.of(phone("Mobile", "+44 7700 900123")), List.of());

        Map<Integer, List<SignatureChange>> out = SignatureChanges.compute(List.of(
                signed(1, "ada@acme.com", full),
                signed(2, "ada@acme.com", shortSig),
                signed(3, "ada@acme.com", card("engineer ", "Acme  Ltd",
                        List.of(phone("Mobile", "+44 7700 900123")), List.of("http://acme.example?utm=x")))));

        assertThat(out).isEmpty();
    }

    @Test
    void newSitesAreReportedAndSendersAreTrackedSeparately() {
        Map<Integer, List<SignatureChange>> out = SignatureChanges.compute(List.of(
                signed(1, "ada@acme.com", card("Engineer", null, List.of(), List.of("https://acme.example"))),
                signed(2, "bob@acme.com", card("Sales", null, List.of(), List.of())),
                signed(3, "ada@acme.com", card("Engineer", null, List.of(),
                        List.of("https://acme.example", "https://ada.example")))));

        assertThat(out).containsOnlyKeys(3);
        assertThat(out.get(3)).singleElement().satisfies(c -> {
            assertThat(c.field()).isEqualTo("site");
            assertThat(c.text()).isEqualTo("New website: https://ada.example");
        });
    }

    @Test
    void cardsWithoutDetailsAreSkipped() {
        Map<Integer, List<SignatureChange>> out = SignatureChanges.compute(List.of(
                signed(1, "ada@acme.com", card(null, null, List.of(), List.of())),
                signed(2, "ada@acme.com", card("Engineer", null, List.of(phone(null, "555 010 0199")), List.of())),
                signed(3, "ada@acme.com", card("Engineer", null, List.of(phone("Phone", "555 010 0200")), List.of()))));

        assertThat(out).containsOnlyKeys(3);
        assertThat(out.get(3)).extracting(SignatureChange::text).containsExactly("New phone number: 555 010 0200");
    }
}

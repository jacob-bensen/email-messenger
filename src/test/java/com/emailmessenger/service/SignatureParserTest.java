package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureParserTest {

    @Test
    void readsTitleCompanyPhonesAndSitesFromATypicalSignature() {
        SignatureCard card = SignatureParser.parse(
                "Ada Lovelace<br>Head of Research<br>Analytical Engines Ltd<br>"
                        + "M: +44 7700 900123<br>Office: (020) 7946 0958<br>www.engines.example",
                "Ada Lovelace", "ada@engines.example").orElseThrow();

        assertThat(card.text()).isEqualTo("Ada Lovelace\nHead of Research\nAnalytical Engines Ltd\n"
                + "M: +44 7700 900123\nOffice: (020) 7946 0958\nwww.engines.example");
        assertThat(card.title()).isEqualTo("Head of Research");
        assertThat(card.company()).isEqualTo("Analytical Engines Ltd");
        assertThat(card.role()).isEqualTo("Head of Research · Analytical Engines Ltd");
        assertThat(card.phones()).containsExactly(
                new SignatureCard.Phone("Mobile", "+44 7700 900123", "+447700900123"),
                new SignatureCard.Phone("Office", "(020) 7946 0958", "02079460958"));
        assertThat(card.sites()).containsExactly("https://www.engines.example");
    }

    @Test
    void splitsATitleAndCompanyOnOneLine() {
        SignatureCard card = SignatureParser.parse("<p>Bob</p><p>CTO | Acme</p>", "Bob", "bob@acme.com")
                .orElseThrow();

        assertThat(card.title()).isEqualTo("CTO");
        assertThat(card.company()).isEqualTo("Acme");
    }

    @Test
    void dropsTheNameFromAOneLineSignature() {
        SignatureCard card = SignatureParser.parse("Ada Lovelace · CTO · Analytical Engines",
                "Ada Lovelace", "ada@x.com").orElseThrow();

        assertThat(card.title()).isEqualTo("CTO");
        assertThat(card.company()).isEqualTo("Analytical Engines");
    }

    @Test
    void aLoneCompanyLineIsTheCompany() {
        SignatureCard card = SignatureParser.parse("Ada<br>Analytical Engines Inc.", "Ada", "ada@x.com")
                .orElseThrow();

        assertThat(card.title()).isNull();
        assertThat(card.company()).isEqualTo("Analytical Engines Inc.");
    }

    @Test
    void skipsALeadingNameWhenTheDisplayNameIsUnknown() {
        SignatureCard card = SignatureParser.parse("Ada Lovelace<br>Engineer", null, "ada@x.com")
                .orElseThrow();

        assertThat(card.title()).isEqualTo("Engineer");
    }

    @Test
    void takesLinksFromAnchorsAndIgnoresMailto() {
        SignatureCard card = SignatureParser.parse(
                "<a href=\"https://acme.example/team\">Our team</a> "
                        + "<a href=\"mailto:ada@acme.example\">ada@acme.example</a> "
                        + "<a href=\"tel:+15550100199\">call me</a>",
                "Ada", "ada@acme.example").orElseThrow();

        assertThat(card.sites()).containsExactly("https://acme.example/team");
        assertThat(card.phones()).extracting(SignatureCard.Phone::tel).containsExactly("+15550100199");
    }

    @Test
    void ignoresDatesShortNumbersClosingsAndDuplicates() {
        SignatureCard card = SignatureParser.parse(
                "Thanks,<br>Ada<br>Since 2026-01-01<br>Ext 1234<br>T: 555-0100-99<br>Tel 555 0100 99<br>"
                        + "https://acme.example/ https://acme.example",
                "Ada", "ada@x.com").orElseThrow();

        assertThat(card.phones()).extracting(SignatureCard.Phone::tel).containsExactly("555010099");
        assertThat(card.sites()).hasSize(1);
        assertThat(card.title()).isNull();
        assertThat(card.company()).isNull();
        assertThat(card.hasDetails()).isTrue();
    }

    @Test
    void anEmptySignatureHasNoCard() {
        assertThat(SignatureParser.parse("", "Ada", "ada@x.com")).isEmpty();
        assertThat(SignatureParser.parse("<p> </p>", "Ada", "ada@x.com")).isEmpty();
    }

    @Test
    void aSignatureWithOnlyTheNameHasNoDetails() {
        SignatureCard card = SignatureParser.parse("Ada", "Ada", "ada@x.com").orElseThrow();

        assertThat(card.hasDetails()).isFalse();
        assertThat(card.text()).isEqualTo("Ada");
    }

    @Test
    void readsTheNameASignatureOpensWithWhenItFitsTheAddress() {
        assertThat(SignatureParser.nameIn("Ada Lovelace<br>CTO", "ada@x.com")).contains("Ada Lovelace");
        assertThat(SignatureParser.nameIn("Kind regards,<br>Ada Lovelace | CTO", "alovelace@x.com"))
                .contains("Ada Lovelace");
        assertThat(SignatureParser.nameIn("Ada Lovelace", "al@x.com")).contains("Ada Lovelace");
        assertThat(SignatureParser.nameIn("Zoé Müller", "zoe.m@x.com")).contains("Zoé Müller");
    }

    @Test
    void doesNotTakeOtherOpeningLinesForAName() {
        assertThat(SignatureParser.nameIn("Ada Lovelace", "info@x.com")).isEmpty();
        assertThat(SignatureParser.nameIn("Analytical Engines<br>Ada Lovelace", "ada@x.com")).isEmpty();
        assertThat(SignatureParser.nameIn("Support Team", "support@x.com")).isEmpty();
        assertThat(SignatureParser.nameIn("Ada", "ada@x.com")).isEmpty();
        assertThat(SignatureParser.nameIn("Sent from my iPhone", "ada@x.com")).isEmpty();
        assertThat(SignatureParser.nameIn("", "ada@x.com")).isEmpty();
    }
}

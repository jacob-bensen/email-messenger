package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureCardTest {

    @Test
    void blankSignatureHasNoCard() {
        assertThat(SignatureCard.parse("")).isNull();
        assertThat(SignatureCard.parse(null)).isNull();
        assertThat(SignatureCard.parse("<div> </div>")).isNull();
    }

    @Test
    void readsLabelledPhonesLinksAndText() {
        SignatureCard card = SignatureCard.parse(
                "<div>Ada Lovelace</div><div>CTO, Analytical Engines</div>"
                + "<div>M: +1 (555) 010-2000 | Office: 555-0100</div>"
                + "<div><a href=\"https://www.engines.example/\">engines.example</a></div>");

        assertThat(card.text()).isEqualTo(
                "Ada Lovelace\nCTO, Analytical Engines\nM: +1 (555) 010-2000 | Office: 555-0100\nengines.example");
        assertThat(card.phones()).containsExactly(
                new SignatureCard.Phone("Mobile", "+1 (555) 010-2000", "+15550102000"),
                new SignatureCard.Phone("Office", "555-0100", "5550100"));
        assertThat(card.links()).containsExactly(
                new SignatureCard.Link("https://www.engines.example/", "engines.example"));
    }

    @Test
    void bareUrlsAndTelLinksAreFoundAndDeduplicated() {
        SignatureCard card = SignatureCard.parse(
                "<p>Grace<br>www.cobol.example, https://cobol.example/team.<br>"
                + "<a href=\"tel:+442071234567\">+44 20 7123 4567</a><br>Tel. +44 20 7123 4567</p>");

        assertThat(card.links()).containsExactly(
                new SignatureCard.Link("https://www.cobol.example", "cobol.example"),
                new SignatureCard.Link("https://cobol.example/team", "cobol.example/team"));
        assertThat(card.phones()).containsExactly(
                new SignatureCard.Phone("Phone", "+44 20 7123 4567", "+442071234567"));
    }

    @Test
    void datesPostcodesAndUrlDigitsAreNotPhones() {
        SignatureCard card = SignatureCard.parse(
                "<div>Out of office 2026-12-24</div><div>1 Main St, San Francisco 94107-1234</div>"
                + "<div>https://example.com/u/5550102000 · ada.5550102000@example.com</div>");

        assertThat(card.phones()).isEmpty();
        assertThat(card.links()).extracting(SignatureCard.Link::label).containsExactly("example.com/u/5550102000");
    }

    @Test
    void unlabelledNumbersNeedAPhoneShape() {
        assertThat(SignatureCard.parse("<div>555 010 2000</div>").phones())
                .extracting(SignatureCard.Phone::tel).containsExactly("5550102000");
        assertThat(SignatureCard.parse("<div>Ref 1234-5678</div>").phones()).isEmpty();
    }

    @Test
    void capsPhonesAndLinks() {
        StringBuilder html = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            html.append("<div>+1 555 010 200").append(i).append(" https://site").append(i).append(".example</div>");
        }
        SignatureCard card = SignatureCard.parse(html.toString());
        assertThat(card.phones()).hasSize(SignatureCard.MAX_PHONES);
        assertThat(card.links()).hasSize(SignatureCard.MAX_LINKS);
    }
}

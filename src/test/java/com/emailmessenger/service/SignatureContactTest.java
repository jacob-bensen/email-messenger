package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureContactTest {

    @Test
    void emptySignatureHasNoContact() {
        assertThat(SignatureContact.parse("")).isEqualTo(SignatureContact.EMPTY);
        assertThat(SignatureContact.parse(null).isEmpty()).isTrue();
    }

    @Test
    void findsPhonesInCommonFormats() {
        SignatureContact c = SignatureContact.parse(
                "<p>Ada Lovelace<br>CTO, Acme Corp<br>Mobile: +44 20 7946 0958<br>"
                + "Office: (555) 123-4567<br>Fax 555.123.4568</p>");

        assertThat(c.phones()).extracting(SignatureContact.Phone::tel)
                .containsExactly("+442079460958", "5551234567", "5551234568");
        assertThat(c.phones().get(1).display()).isEqualTo("(555) 123-4567");
    }

    @Test
    void ignoresDatesShortNumbersAndUrlDigits() {
        SignatureContact c = SignatureContact.parse(
                "<p>Since 2026-01-15 · Suite 400 · 90210<br>"
                + "https://acme.com/team/12345678901</p>");

        assertThat(c.phones()).isEmpty();
        assertThat(c.links()).extracting(SignatureContact.Link::url)
                .containsExactly("https://acme.com/team/12345678901");
    }

    @Test
    void deduplicatesTheSameNumberWrittenTwice() {
        SignatureContact c = SignatureContact.parse("<p>+1 555 010 0100<br>+1-555-010-0100</p>");

        assertThat(c.phones()).hasSize(1);
        assertThat(c.phones().get(0).display()).isEqualTo("+1 555 010 0100");
    }

    @Test
    void collectsWebLinksFromAnchorsAndText() {
        SignatureContact c = SignatureContact.parse(
                "<p><a href=\"https://acme.com/\">Acme</a> | www.lovelace.dev. "
                + "<a href=\"mailto:ada@acme.com\">Mail</a> <a href=\"tel:+15550100\">Call</a></p>");

        assertThat(c.links()).extracting(SignatureContact.Link::url)
                .containsExactly("https://acme.com/", "https://www.lovelace.dev");
        assertThat(c.links()).extracting(SignatureContact.Link::label)
                .containsExactly("acme.com", "lovelace.dev");
    }

    @Test
    void capsEachListAtFive() {
        StringBuilder html = new StringBuilder("<p>");
        for (int i = 0; i < 8; i++) {
            html.append("https://site").append(i).append(".com 555-010-010").append(i).append("<br>");
        }
        SignatureContact c = SignatureContact.parse(html.append("</p>").toString());

        assertThat(c.links()).hasSize(SignatureContact.MAX_ITEMS);
        assertThat(c.phones()).hasSize(SignatureContact.MAX_ITEMS);
    }
}

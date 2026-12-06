package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureParserTest {

    private final SignatureParser parser = new SignatureParser();

    private ContactCard parse(String html) {
        return parser.parse(html, "Ada Lovelace", "ada@acme.example");
    }

    @Test
    void parsesTitleCompanyPhonesAndWebsiteFromATypicalSignature() {
        ContactCard card = parse("""
                <p>Ada Lovelace<br>Head of Engineering, Acme Corp<br>
                M: +1 (555) 010-0100 | T: +1 555 010 0199<br>
                <a href="https://acme.example/">acme.example</a></p>""");

        assertThat(card.jobTitle()).isEqualTo("Head of Engineering");
        assertThat(card.company()).isEqualTo("Acme Corp");
        assertThat(card.phones()).containsExactly(
                new ContactCard.Phone("mobile", "+1 (555) 010-0100", "+15550100100"),
                new ContactCard.Phone("work", "+1 555 010 0199", "+15550100199"));
        assertThat(card.websites()).containsExactly("https://acme.example");
        assertThat(card.role()).isEqualTo("Head of Engineering · Acme Corp");
    }

    @Test
    void takesTheCompanyFromTheLineAfterTheTitle() {
        ContactCard card = parse("<div>Ada</div><div>Senior Software Engineer</div><div>Analytical Engines</div>");

        assertThat(card.jobTitle()).isEqualTo("Senior Software Engineer");
        assertThat(card.company()).isEqualTo("Analytical Engines");
    }

    @Test
    void splitsTitleAtCompanyAndRecognisesCompanySuffixLines() {
        assertThat(parse("<p>CTO at Babbage Labs</p>"))
                .extracting(ContactCard::jobTitle, ContactCard::company)
                .containsExactly("CTO", "Babbage Labs");
        assertThat(parse("<p>Co-founder | Engines Ltd</p>"))
                .extracting(ContactCard::jobTitle, ContactCard::company)
                .containsExactly("Co-founder", "Engines Ltd");
        assertThat(parse("<p>Babbage &amp; Sons GmbH</p>").company()).isEqualTo("Babbage & Sons GmbH");
    }

    @Test
    void leavesFieldsEmptyRatherThanGuessing() {
        ContactCard card = parse("""
                <p>Ada<br>Sent from my iPhone<br>1 Infinite Loop, Cupertino, CA 95014<br>
                Meeting on 2026-12-06<br>J.Smith</p>""");

        assertThat(card.isEmpty()).isTrue();
        assertThat(parse("")).isEqualTo(ContactCard.EMPTY);
        assertThat(parse(null)).isEqualTo(ContactCard.EMPTY);
    }

    @Test
    void ignoresTheNameAndEmailLinesAndMailtoLinks() {
        ContactCard card = parse("""
                <p>Ada Lovelace<br><a href="mailto:ada@acme.example">ada@acme.example</a></p>""");

        assertThat(card.isEmpty()).isTrue();
    }

    @Test
    void readsTelLinksAndKeepsTheWrittenLabelWhenTheyRepeatTheText() {
        ContactCard card = parse("""
                <p>Cell: <a href="tel:+447700900123">+44 7700 900123</a><br>
                <a href="tel:02079460000">020 7946 0000</a><br>Fax 020 7946 0001</p>""");

        assertThat(card.phones()).containsExactly(
                new ContactCard.Phone("mobile", "+44 7700 900123", "+447700900123"),
                new ContactCard.Phone(null, "020 7946 0000", "02079460000"),
                new ContactCard.Phone("fax", "020 7946 0001", "02079460001"));
        assertThat(card.phones().get(2).isFax()).isTrue();
    }

    @Test
    void normalisesBareAndWwwSitesAndCapsTheLists() {
        ContactCard card = parse("""
                <p>www.acme.example | https://blog.acme.example/posts<br>
                acme.example<br>https://four.example<br>https://five.example<br>
                1 555 000 0001<br>1 555 000 0002<br>1 555 000 0003<br>1 555 000 0004</p>""");

        assertThat(card.websites()).containsExactly(
                "https://www.acme.example", "https://blog.acme.example/posts", "https://acme.example");
        assertThat(card.phones()).hasSize(SignatureParser.MAX_PHONES);
    }

    @Test
    void doesNotTreatSignOffsOrLongSentencesAsARole() {
        ContactCard card = parse("""
                <p>Best regards,<br>This email and any attachments are confidential and intended for the
                named recipient only, including the head of department.</p>""");

        assertThat(card.jobTitle()).isNull();
        assertThat(card.company()).isNull();
        assertThat(List.of(card.phones(), card.websites())).allMatch(List::isEmpty);
    }
}

package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ContactCardsTest {

    @Test
    void blankSignatureHasNoCard() {
        assertThat(ContactCards.parse("", "Ada", "ada@acme.com")).isNull();
        assertThat(ContactCards.parse(null, "Ada", "ada@acme.com")).isNull();
        assertThat(ContactCards.parse("<p> </p>", "Ada", "ada@acme.com")).isNull();
    }

    @Test
    void parsesAStackedSignature() {
        ContactCard card = ContactCards.parse(
                "Ada Lovelace<br>Head of Research<br>Analytical Engines Ltd<br>"
                + "Tel: +44 20 7946 0000<br>Mobile: (555) 010-0199<br>www.engines.co.uk<br>ada@engines.co.uk",
                "Ada Lovelace", "ada@engines.co.uk");

        assertThat(card.title()).isEqualTo("Head of Research");
        assertThat(card.company()).isEqualTo("Analytical Engines Ltd");
        assertThat(card.phones()).containsExactly(
                new ContactCard.Phone("+44 20 7946 0000", "tel:+442079460000"),
                new ContactCard.Phone("(555) 010-0199", "tel:5550100199"));
        assertThat(card.links()).containsExactly("https://www.engines.co.uk");
        assertThat(card.lines()).containsExactly("Ada Lovelace", "Head of Research", "Analytical Engines Ltd",
                "Tel: +44 20 7946 0000", "Mobile: (555) 010-0199", "www.engines.co.uk", "ada@engines.co.uk");
        assertThat(card.role()).isEqualTo("Head of Research · Analytical Engines Ltd");
        assertThat(card.hasDetails()).isTrue();
    }

    @Test
    void splitsTitleAtCompanyOnOneLine() {
        assertThat(ContactCards.parse("<p>Bob</p><p>Site Manager at Builder &amp; Sons</p>", "Bob", "b@x.com"))
                .extracting(ContactCard::title, ContactCard::company)
                .containsExactly("Site Manager", "Builder & Sons");
        assertThat(ContactCards.parse("Senior Engineer | Acme", null, "b@x.com"))
                .extracting(ContactCard::title, ContactCard::company)
                .containsExactly("Senior Engineer", "Acme");
        assertThat(ContactCards.parse("Director, Widgets Inc.", null, "b@x.com"))
                .extracting(ContactCard::title, ContactCard::company)
                .containsExactly("Director", "Widgets Inc.");
    }

    @Test
    void aCommaBeforeADepartmentIsNotACompany() {
        ContactCard card = ContactCards.parse("Carol<br>VP, Engineering", "Carol", "c@x.com");
        assertThat(card.title()).isEqualTo("VP, Engineering");
        assertThat(card.company()).isNull();
    }

    @Test
    void takesTheLineAfterTheTitleAsTheCompanyButNotAnAddress() {
        assertThat(ContactCards.parse("Dan<br>Product Designer<br>Northwind<br>Seattle", "Dan", "d@x.com").company())
                .isEqualTo("Northwind");
        assertThat(ContactCards.parse("Dan<br>Product Designer<br>221B Baker Street", "Dan", "d@x.com").company())
                .isNull();
    }

    @Test
    void staysQuietWithoutRecognisableFields() {
        ContactCard card = ContactCards.parse("Cheers,<br>Eve<br>Sent from my phone", "Eve", "e@x.com");
        assertThat(card.title()).isNull();
        assertThat(card.company()).isNull();
        assertThat(card.phones()).isEmpty();
        assertThat(card.links()).isEmpty();
        assertThat(card.hasDetails()).isFalse();
        assertThat(card.lines()).containsExactly("Cheers,", "Eve", "Sent from my phone");
    }

    @Test
    void ignoresDatesShortNumbersAndEmailDomains() {
        ContactCard card = ContactCards.parse(
                "Out of office 2026-12-24<br>Suite 100, Zip 94103<br>frank@frank.io<br>St.James House",
                "Frank", "frank@frank.io");
        assertThat(card.phones()).isEmpty();
        assertThat(card.links()).isEmpty();
    }

    @Test
    void collectsHttpLinksFromAnchorsAndTextButNotMailto() {
        ContactCard card = ContactCards.parse(
                "<a href=\"https://acme.com/team\">Our team</a> <a href=\"mailto:g@acme.com\">mail</a><br>"
                + "Blog: https://blog.acme.com/, also acme.com/team and acme.io",
                "Grace", "g@acme.com");
        assertThat(card.links()).containsExactly("https://acme.com/team", "https://blog.acme.com/", "https://acme.io");
    }

    @Test
    void deduplicatesPhonesByDigitsAndCapsLists() {
        ContactCard card = ContactCards.parse(
                "+1 555 010 0100<br>+1 (555) 010-0100<br>555 010 0101<br>555 010 0102<br>555 010 0103",
                null, "h@x.com");
        assertThat(card.phones()).extracting(ContactCard.Phone::uri)
                .containsExactly("tel:+15550100100", "tel:5550100101", "tel:5550100102");
    }
}

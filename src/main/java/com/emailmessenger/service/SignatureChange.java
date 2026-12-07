package com.emailmessenger.service;

import java.util.List;

/**
 * A contact detail of an inbound message's sender that differs from their
 * earlier signatures in the conversation (docs/API.md §5.6
 * {@code messages[].signatureChange}), shown as a timeline note before the
 * bubble.
 */
public record SignatureChange(String summary, List<Field> changes) {

    public enum Kind {
        PHONE("phone", "phone number"),
        TITLE("title", "title"),
        COMPANY("company", "company"),
        SITE("site", "web site");

        private final String wireName;
        private final String noun;

        Kind(String wireName, String noun) {
            this.wireName = wireName;
            this.noun = noun;
        }

        public String wireName() {
            return wireName;
        }

        String noun() {
            return noun;
        }
    }

    public record Field(Kind kind, String from, String to) {}
}

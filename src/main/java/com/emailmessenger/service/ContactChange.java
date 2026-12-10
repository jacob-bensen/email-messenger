package com.emailmessenger.service;

/**
 * One contact detail that differs between a person's signature on this message
 * and on their previous signed message in the same conversation
 * (docs/API.md §5.6 {@code contactChanges}). {@code before} and {@code after}
 * are display text; phones and sites list only the values that differ.
 */
public record ContactChange(Field field, String before, String after) {

    public enum Field {
        TITLE("title", "job title"),
        COMPANY("company", "company"),
        PHONE("phone", "phone number"),
        SITE("site", "website");

        private final String wire;
        private final String noun;

        Field(String wire, String noun) {
            this.wire = wire;
            this.noun = noun;
        }

        public String wire() {
            return wire;
        }

        public String noun() {
            return noun;
        }
    }
}

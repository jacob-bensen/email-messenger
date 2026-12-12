package com.emailmessenger.service;

/**
 * One contact detail a sender's signature changed (docs/API.md §5.6
 * {@code messages[].signatureChanges}). {@code before} and {@code after} are
 * as written; for phones and sites, the whole list joined with ", ".
 */
public record SignatureChange(Field field, String before, String after) {

    public enum Field {
        TITLE("title", "job title"),
        COMPANY("company", "company"),
        PHONE("phone", "phone number"),
        SITE("site", "website");

        private final String wire;
        private final String label;

        Field(String wire, String label) {
            this.wire = wire;
            this.label = label;
        }

        /** The API value. */
        public String wire() {
            return wire;
        }

        /** Human wording for "Ada's … changed". */
        public String label() {
            return label;
        }
    }

    public String label() {
        return field.label();
    }
}

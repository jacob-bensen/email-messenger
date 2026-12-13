package com.emailmessenger.service;

/**
 * One field of a sender's signature card that differs from what their earlier
 * signatures showed (docs/API.md §5.6 {@code signatureChanges}).
 */
public record SignatureChange(Field field, String before, String after) {

    public enum Field {
        TITLE("title", "job title"),
        COMPANY("company", "company"),
        PHONES("phones", "phone number");

        private final String wire;
        private final String label;

        Field(String wire, String label) {
            this.wire = wire;
            this.label = label;
        }

        public String wire() {
            return wire;
        }

        public String label() {
            return label;
        }
    }

    /** "Ada Lovelace's phone number changed: … → …" — the same wording the apps use. */
    public String describe(String who) {
        return who + "'s " + field.label() + " changed: " + before + " → " + after;
    }
}

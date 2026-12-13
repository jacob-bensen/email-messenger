package com.emailmessenger.service;

/**
 * One detail of a sender's signature that differs from what their earlier
 * signatures in the conversation said (docs/API.md §5.6
 * {@code messages[].signatureChanges}). {@code before} is null only for a
 * phone number that was added rather than replaced.
 */
public record SignatureChange(Field field, String before, String after) {

    public enum Field {
        TITLE("title"), COMPANY("company"), PHONE("phone number");

        private final String noun;

        Field(String noun) {
            this.noun = noun;
        }

        /** The wire value (docs/API.md §5.6). */
        public String apiName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** "Ada's title changed: Engineer → CTO", or "Ada added a phone number: …". */
    public String describe(String who) {
        if (before == null) {
            return who + " added a " + field.noun + ": " + after;
        }
        return who + "'s " + field.noun + " changed: " + before + " → " + after;
    }
}

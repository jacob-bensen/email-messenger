package com.emailmessenger.service;

/**
 * One field of a person's signature that changed in a message (docs/API.md
 * §5.6 {@code signatureChanges}): {@code before} is that field in their
 * previous signature that had it, {@code after} in this message's.
 */
public record SignatureChange(Field field, String before, String after) {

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

    /** "Ada Lovelace's phone number changed", the website's (and the app's) timeline line. */
    public String describe(String who) {
        return who + "'s " + field.noun() + " changed";
    }
}

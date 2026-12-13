package com.emailmessenger.service;

import java.util.Locale;

/**
 * One field of a sender's signature that was replaced since their previous
 * signed message in the conversation (docs/API.md §5.6
 * {@code signatureChanges}). {@code label} is the phone's label, null for
 * title and company.
 */
public record SignatureChange(Field field, String label, String previous, String current) {

    public enum Field {
        TITLE, COMPANY, PHONE;

        public String wireName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** "New title: CTO (was Head of Research)". */
    public String text() {
        String what = switch (field) {
            case TITLE -> "title";
            case COMPANY -> "company";
            case PHONE -> (label == null ? "phone" : label.toLowerCase(Locale.ROOT)) + " number";
        };
        return "New " + what + ": " + current + " (was " + previous + ")";
    }
}

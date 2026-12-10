package com.emailmessenger.service;

import java.util.Locale;

/**
 * One way a sender's signature card differs from the one on their previous
 * signed message in the conversation (docs/API.md §5.6
 * {@code messages[].signatureChanges}). {@code field} is "title", "company",
 * "phone" or "site"; {@code from} is null when the value is new, else the
 * value it replaced. {@code label} is the phone's label ("Mobile"), if any.
 */
public record SignatureChange(String field, String label, String from, String to) {

    public static final String TITLE = "title";
    public static final String COMPANY = "company";
    public static final String PHONE = "phone";
    public static final String SITE = "site";

    /** "New mobile number: +44 …" / "Title changed: Engineer → CTO", for the website timeline. */
    public String summary() {
        String noun = switch (field) {
            case TITLE -> "title";
            case COMPANY -> "company";
            case PHONE -> label == null ? "phone number" : label.toLowerCase(Locale.ROOT) + " number";
            default -> "website";
        };
        if (from == null) {
            return "New " + noun + ": " + to;
        }
        return Character.toUpperCase(noun.charAt(0)) + noun.substring(1) + " changed: " + from + " → " + to;
    }
}

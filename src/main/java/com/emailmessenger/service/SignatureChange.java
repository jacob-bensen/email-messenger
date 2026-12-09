package com.emailmessenger.service;

/**
 * One field a sender's signature changed on a message, compared with their
 * earlier messages in the conversation (docs/API.md §5.6
 * {@code signatureChanges}). {@code field} is "title", "company" or "phone".
 */
public record SignatureChange(String field, String previous, String current) {

    public static final String TITLE = "title";
    public static final String COMPANY = "company";
    public static final String PHONE = "phone";

    /** The timeline note, worded as API.md §5.6 tells clients to word it. */
    public String note() {
        String lead = switch (field) {
            case TITLE -> "New title: ";
            case COMPANY -> "Now at ";
            default -> "New phone number: ";
        };
        return lead + current + " (was " + previous + ")";
    }
}

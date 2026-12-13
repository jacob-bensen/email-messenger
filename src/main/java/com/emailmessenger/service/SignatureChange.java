package com.emailmessenger.service;

/** One contact detail that differs from the sender's previous signature (docs/API.md §5.6). */
public record SignatureChange(String field, String from, String to) {

    public static final String TITLE = "title";
    public static final String COMPANY = "company";
    public static final String PHONE = "phone";

    /** "job title", "company", "phone number" — for the timeline line. */
    public String fieldLabel() {
        return switch (field) {
            case TITLE -> "job title";
            case PHONE -> "phone number";
            default -> field;
        };
    }
}

package com.emailmessenger.service;

/**
 * One field of a sender's signature that a message replaced (docs/API.md §5.6
 * {@code signatureChanges}). {@code label} is the phone's label, null for title
 * and company and for unlabelled phones.
 */
public record SignatureChange(Field field, String label, String from, String to) {

    public enum Field { TITLE, COMPANY, PHONE }

    /** The sentence the website and the API show: "Mobile number changed: a → b". */
    public String text() {
        String what = switch (field) {
            case TITLE -> "Title";
            case COMPANY -> "Company";
            case PHONE -> (label == null ? "Phone" : label) + " number";
        };
        return what + " changed: " + from + " → " + to;
    }
}

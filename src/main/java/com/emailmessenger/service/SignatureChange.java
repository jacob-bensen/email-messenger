package com.emailmessenger.service;

/**
 * One way a sender's signature differs from their earlier ones in a
 * conversation (docs/API.md §5.6 {@code signatureChanges}). {@code from} is
 * null for a value the sender never had before.
 */
public record SignatureChange(Field field, String label, String from, String to) {

    public enum Field {
        TITLE, COMPANY, PHONE, SITE;

        public String wire() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** "Title", "Company", "Mobile" (a phone's label, else "Phone") or "Website". */
    public String fieldLabel() {
        return switch (field) {
            case TITLE -> "Title";
            case COMPANY -> "Company";
            case PHONE -> label != null ? label : "Phone";
            case SITE -> "Website";
        };
    }

    /** "Mobile changed: +44 1 → +44 2", "New website: https://…", "Title: CTO". */
    public String summary() {
        if (from != null) {
            return fieldLabel() + " changed: " + from + " → " + to;
        }
        return switch (field) {
            case PHONE -> "New " + (label != null ? label.toLowerCase(java.util.Locale.ROOT) + " number" : "phone number")
                    + ": " + to;
            case SITE -> "New website: " + to;
            default -> fieldLabel() + ": " + to;
        };
    }
}

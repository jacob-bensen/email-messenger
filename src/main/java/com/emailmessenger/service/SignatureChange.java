package com.emailmessenger.service;

import java.util.Locale;

/**
 * One difference between a sender's signature card and their previous one
 * (docs/API.md §5.6 {@code signatureChanges}). {@code label} is set for
 * phones only; {@code before} is null for ADDED, {@code after} for REMOVED.
 */
public record SignatureChange(Field field, Kind kind, String label, String before, String after) {

    public enum Field { TITLE, COMPANY, PHONE, SITE }

    public enum Kind { ADDED, CHANGED, REMOVED }

    /** The website's timeline note, e.g. "Mobile number changed: A → B". */
    public String summary() {
        String noun = switch (field) {
            case TITLE -> "title";
            case COMPANY -> "company";
            case SITE -> "website";
            case PHONE -> (label == null || label.equalsIgnoreCase("phone")
                    ? "phone" : label.toLowerCase(Locale.ROOT)) + " number";
        };
        return switch (kind) {
            case ADDED -> "New " + noun + ": " + after;
            case CHANGED -> capitalize(noun) + " changed: " + before + " → " + after;
            case REMOVED -> capitalize(noun) + " removed: " + before;
        };
    }

    private static String capitalize(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}

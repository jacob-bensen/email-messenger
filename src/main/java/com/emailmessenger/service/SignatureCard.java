package com.emailmessenger.service;

import java.util.List;

/**
 * Structured fields read out of one person's latest signature (docs/API.md
 * §5.6 {@code members[].signature}). {@code text} is the whole signature as
 * plain text; the other fields are best-effort and may be empty even when
 * {@code text} is not.
 */
public record SignatureCard(
    String text,
    String title,
    String company,
    List<Phone> phones,
    List<String> sites
) {

    /** A phone number as written, with its label ("Mobile") if one preceded it. */
    public record Phone(String label, String number, String tel) {}

    public boolean hasDetails() {
        return title != null || company != null || !phones.isEmpty() || !sites.isEmpty();
    }

    /** "Title · Company", either part alone, or null. */
    public String role() {
        if (title != null && company != null) {
            return title + " · " + company;
        }
        return title != null ? title : company;
    }
}

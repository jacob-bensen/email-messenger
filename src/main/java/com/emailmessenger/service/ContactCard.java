package com.emailmessenger.service;

import java.util.List;

/**
 * Structured fields parsed from one person's latest signature
 * (docs/API.md §5.6 {@code members[].contact}). {@code title} and
 * {@code company} are null unless the signature states them recognisably.
 */
public record ContactCard(
    String title,
    String company,
    List<Phone> phones,
    List<String> links,
    List<String> lines
) {
    /** A phone number as written, plus the {@code tel:} URI to dial it. */
    public record Phone(String display, String uri) {}

    /** True when there is anything beyond the raw lines to show as a card header. */
    public boolean hasDetails() {
        return title != null || company != null || !phones.isEmpty() || !links.isEmpty();
    }

    /** "Title · Company", either alone, or "" when neither is known. */
    public String role() {
        if (title != null && company != null) {
            return title + " · " + company;
        }
        return title != null ? title : company != null ? company : "";
    }
}

package com.emailmessenger.service;

import java.util.List;

/**
 * Structured fields parsed out of an email signature (docs/API.md §5.6
 * {@code contactCard}). Any field may be missing; {@link #isEmpty()} cards are
 * not shown.
 */
public record ContactCard(
    String jobTitle,
    String company,
    List<Phone> phones,
    List<String> websites
) {
    public static final ContactCard EMPTY = new ContactCard(null, null, List.of(), List.of());

    /** {@code label} is "mobile", "work", "fax" or null; {@code dial} is "+" and digits only. */
    public record Phone(String label, String number, String dial) {
        public boolean isFax() {
            return "fax".equals(label);
        }
    }

    public boolean isEmpty() {
        return jobTitle == null && company == null && phones.isEmpty() && websites.isEmpty();
    }

    /** "Head of Engineering · Acme Corp", either half alone, or null. */
    public String role() {
        if (jobTitle != null && company != null) {
            return jobTitle + " · " + company;
        }
        return jobTitle != null ? jobTitle : company;
    }
}

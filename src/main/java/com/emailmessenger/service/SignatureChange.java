package com.emailmessenger.service;

/**
 * One thing a sender's signature now says differently (docs/API.md §5.6
 * {@code signatureChanges}). {@code from} is null for a new value;
 * {@code label} is set for phones only; {@code text} is the shown wording.
 */
public record SignatureChange(String field, String label, String from, String to, String text) {

    static final String TITLE = "title";
    static final String COMPANY = "company";
    static final String PHONE = "phone";
    static final String SITE = "site";
}

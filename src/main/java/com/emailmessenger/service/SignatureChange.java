package com.emailmessenger.service;

/**
 * One contact detail a sender's signature replaced (docs/API.md §5.6
 * {@code signatureChanges}): {@code field} is "title", "company", "phone" or
 * "site"; {@code before} the value their earlier signatures showed.
 */
public record SignatureChange(String field, String before, String after) {

    public static final String TITLE = "title";
    public static final String COMPANY = "company";
    public static final String PHONE = "phone";
    public static final String SITE = "site";

    /** "phone number", "job title", … for "Ada's phone number changed". */
    public String fieldLabel() {
        return switch (field) {
            case TITLE -> "job title";
            case COMPANY -> "company";
            case PHONE -> "phone number";
            default -> "website";
        };
    }
}

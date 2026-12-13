package com.emailmessenger.service;

import java.time.LocalDateTime;
import java.util.Locale;

/**
 * A contact detail a member's signatures used to show and later replaced
 * (docs/API.md §5.6 {@code members[].pastDetails}): {@code field} as in
 * {@link SignatureChange}, {@code value} the old value, {@code until} when
 * the replacing message was sent.
 */
public record PastDetail(String field, String value, LocalDateTime until) {

    /** Comparison key: phones by their digits, sites ignoring case and a trailing "/", text ignoring case. */
    static String key(String field, String value) {
        return switch (field) {
            case SignatureChange.PHONE -> value.replaceAll("[^0-9+]", "");
            case SignatureChange.SITE -> SignatureHistory.siteKey(value);
            default -> value.toLowerCase(Locale.ROOT);
        };
    }

    String key() {
        return key(field, value);
    }

    /** The value is on {@code card}, so it is not "past" there. */
    boolean isOn(SignatureCard card) {
        return switch (field) {
            case SignatureChange.TITLE -> value.equalsIgnoreCase(card.title());
            case SignatureChange.COMPANY -> value.equalsIgnoreCase(card.company());
            case SignatureChange.PHONE -> card.phones().stream()
                    .anyMatch(p -> key(SignatureChange.PHONE, p.number()).equals(key()));
            default -> card.sites().stream().anyMatch(s -> SignatureHistory.siteKey(s).equals(key()));
        };
    }

    public String fieldLabel() {
        return new SignatureChange(field, value, value).fieldLabel();
    }
}

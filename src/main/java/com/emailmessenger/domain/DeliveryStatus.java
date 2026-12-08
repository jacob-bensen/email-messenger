package com.emailmessenger.domain;

/**
 * Delivery state of a message the user sent through ConexusMail
 * ({@code docs/API.md} §5.6 {@code delivery}). Only moves forward:
 * SENT → DELIVERED, and either → FAILED.
 */
public enum DeliveryStatus {
    SENT,
    DELIVERED,
    FAILED;

    /** The wire value: {@code "sent"}, {@code "delivered"}, {@code "failed"}. */
    public String wireName() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}

package com.emailmessenger.domain;

/** Delivery state of an outbound message (API.md §5.6 {@code delivery.status}). */
public enum DeliveryStatus {
    SENT,
    FAILED
}

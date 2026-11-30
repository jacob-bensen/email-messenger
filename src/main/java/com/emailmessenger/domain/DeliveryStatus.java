package com.emailmessenger.domain;

/** Delivery state of a message sent from ConexusMail ({@code docs/API.md} §5.6). */
public enum DeliveryStatus {
    SENT,
    DELIVERED,
    FAILED
}

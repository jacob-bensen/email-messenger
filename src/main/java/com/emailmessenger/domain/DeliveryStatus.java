package com.emailmessenger.domain;

/** Delivery state of an outbound message ({@code docs/API.md} §5.6 {@code deliveryStatus}). */
public enum DeliveryStatus {
    SENT("sent"),
    FAILED("failed");

    private final String wireValue;

    DeliveryStatus(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }
}

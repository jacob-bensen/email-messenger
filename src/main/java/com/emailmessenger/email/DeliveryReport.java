package com.emailmessenger.email;

import java.util.List;

/**
 * An RFC 3464 delivery status notification ("bounce").
 *
 * @param originalMessageId Message-ID of the mail it reports on, from the
 *                          returned headers; null when they were not returned
 * @param failed            recipients whose {@code Action} is {@code failed}
 */
record DeliveryReport(String originalMessageId, List<FailedRecipient> failed) {

    record FailedRecipient(String address, String reason) {}

    DeliveryReport {
        failed = List.copyOf(failed);
    }

    /** "bob@x: 550 5.1.1 User unknown; carol@y: 5.2.2", capped at {@code max} chars. */
    String summary(int max) {
        String joined = String.join("; ", failed.stream()
                .map(r -> r.reason() == null ? r.address() : r.address() + ": " + r.reason())
                .toList());
        if (joined.isBlank()) {
            return null;
        }
        return joined.length() <= max ? joined : joined.substring(0, max - 1) + "…";
    }
}

package com.emailmessenger.email;

import java.util.List;

/**
 * A parsed bounce report (RFC 3464 delivery status notification).
 *
 * @param originalMessageIds Message-IDs that may name the bounced message: the
 *                           returned headers' Message-ID first, then the
 *                           report's own In-Reply-To and References
 * @param failures           recipients whose {@code Action} is {@code failed};
 *                           empty for delay / relay / success reports
 */
record DeliveryReport(List<String> originalMessageIds, List<Failure> failures) {

    DeliveryReport {
        originalMessageIds = List.copyOf(originalMessageIds);
        failures = List.copyOf(failures);
    }

    /** @param diagnostic the Diagnostic-Code (else Status) text, or null */
    record Failure(String recipient, String diagnostic) {

        String describe() {
            if (recipient == null) return diagnostic == null ? "Undeliverable" : diagnostic;
            return diagnostic == null ? recipient : recipient + ": " + diagnostic;
        }
    }

    /** The one-line reason stored on the message (§5.6 {@code deliveryError}). */
    String reason() {
        return String.join("; ", failures.stream().map(Failure::describe).distinct().toList());
    }
}

package com.emailmessenger.email;

import java.util.List;

/**
 * The failed part of a bounce (RFC 3464 delivery status notification).
 *
 * @param originalMessageIds Message-IDs the bounce quotes, most specific first
 *                           (the returned message's own header, then the
 *                           bounce's In-Reply-To and References)
 * @param failedRecipients   lower-cased addresses with {@code Action: failed}
 * @param reason             the first failed recipient's diagnostic, or null
 */
record DeliveryReport(List<String> originalMessageIds, List<String> failedRecipients, String reason) {

    DeliveryReport {
        originalMessageIds = List.copyOf(originalMessageIds);
        failedRecipients = List.copyOf(failedRecipients);
    }
}

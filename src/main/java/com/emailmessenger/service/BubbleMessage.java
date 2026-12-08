package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.DeliveryStatus;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

public record BubbleMessage(
    Long messageId,
    String bodyHtml,
    LocalDateTime sentAt,
    List<Attachment> attachments,
    boolean outbound,
    // DB id of the message this one is a reply to, when that message is also in
    // the same conversation view — lets the UI link to it instead of quoting it.
    Long replyToMessageId,
    // Null for received mail (API.md §5.6 delivery).
    DeliveryStatus deliveryStatus,
    String deliveryError,
    List<String> deliveryFailedRecipients
) {
    public boolean deliveryFailed() {
        return deliveryStatus == DeliveryStatus.FAILED;
    }

    /** Tooltip for a failed bubble: the bounce reason, else a generic line. */
    public String deliveryFailureText() {
        String who = deliveryFailedRecipients == null || deliveryFailedRecipients.isEmpty()
                ? "" : " to " + String.join(", ", deliveryFailedRecipients);
        return "The message" + who + " bounced"
                + (deliveryError == null ? "." : ": " + deliveryError);
    }

    /** UTC epoch millis for the view; the browser renders it in local time. */
    public Long sentAtEpochMilli() {
        return sentAt == null ? null : sentAt.toInstant(ZoneOffset.UTC).toEpochMilli();
    }
}

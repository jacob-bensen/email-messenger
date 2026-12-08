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
    // Null for received mail and for sends from other clients (docs/API.md §5.6).
    DeliveryStatus delivery,
    String deliveryError
) {
    /**
     * The status line under this bubble (docs/API.md §5.6 display rule):
     * "Not delivered" on any failed send, "Sent" / "Delivered" only on the
     * conversation's newest outbound message; null otherwise.
     */
    public String deliveryLabel(Long latestOutboundMessageId) {
        if (delivery == null) {
            return null;
        }
        if (delivery == DeliveryStatus.FAILED) {
            return "Not delivered";
        }
        if (messageId == null || !messageId.equals(latestOutboundMessageId)) {
            return null;
        }
        return delivery == DeliveryStatus.DELIVERED ? "Delivered" : "Sent";
    }

    public boolean deliveryFailed() {
        return delivery == DeliveryStatus.FAILED;
    }

    /** UTC epoch millis for the view; the browser renders it in local time. */
    public Long sentAtEpochMilli() {
        return sentAt == null ? null : sentAt.toInstant(ZoneOffset.UTC).toEpochMilli();
    }
}

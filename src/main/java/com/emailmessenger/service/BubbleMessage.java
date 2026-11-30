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
    // Null for received mail and for sent mail not sent through ConexusMail.
    DeliveryStatus deliveryStatus,
    String deliveryError
) {
    public boolean deliveryFailed() {
        return deliveryStatus == DeliveryStatus.FAILED;
    }

    /** UTC epoch millis for the view; the browser renders it in local time. */
    public Long sentAtEpochMilli() {
        return sentAt == null ? null : sentAt.toInstant(ZoneOffset.UTC).toEpochMilli();
    }
}

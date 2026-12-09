package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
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
    // Outbound only: a bounce came back for it (API.md §5.6 `delivery`).
    boolean deliveryFailed,
    String deliveryError,
    // The copy a "Send again" recorded for this failed message (API.md §5.8.3).
    Long resentAsMessageId,
    // Inbound only: how the sender's signature card differs from their
    // previous one (API.md §5.6 `signatureChanges`); empty when unchanged.
    List<SignatureChange> signatureChanges
) {
    /** A failed send that has not been sent again yet (API.md §5.8.3). */
    public boolean resendable() {
        return deliveryFailed && resentAsMessageId == null;
    }

    /** UTC epoch millis for the view; the browser renders it in local time. */
    public Long sentAtEpochMilli() {
        return sentAt == null ? null : sentAt.toInstant(ZoneOffset.UTC).toEpochMilli();
    }
}

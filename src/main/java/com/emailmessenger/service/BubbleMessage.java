package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.Message;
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
    // Null unless a bounce reported this outbound message undeliverable.
    DeliveryFailure deliveryFailure
) {
    public record DeliveryFailure(LocalDateTime failedAt, List<String> recipients, String reason) {

        static DeliveryFailure of(Message message) {
            if (message.getDeliveryFailedAt() == null || message.getDeliveryFailedRecipients().isEmpty()) {
                return null;
            }
            return new DeliveryFailure(message.getDeliveryFailedAt(),
                    message.getDeliveryFailedRecipients(), message.getDeliveryFailureReason());
        }
    }

    /** UTC epoch millis for the view; the browser renders it in local time. */
    public Long sentAtEpochMilli() {
        return sentAt == null ? null : sentAt.toInstant(ZoneOffset.UTC).toEpochMilli();
    }
}

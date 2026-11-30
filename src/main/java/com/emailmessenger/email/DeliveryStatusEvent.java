package com.emailmessenger.email;

import java.util.List;

/**
 * Published when a mailbox import changes the delivery status of a message the
 * user sent (Message-ID seen again, or a bounce naming it). Fanned out as the
 * SSE event {@code message-status} ({@code docs/API.md} §5.24).
 */
public record DeliveryStatusEvent(Long userId, List<String> conversationKeys) {

    public DeliveryStatusEvent {
        conversationKeys = List.copyOf(conversationKeys);
    }
}

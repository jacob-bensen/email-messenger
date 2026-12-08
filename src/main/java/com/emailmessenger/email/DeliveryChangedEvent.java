package com.emailmessenger.email;

import java.util.List;

/**
 * Published when an import changed the delivery state of one of the user's
 * sent messages (a bounce arrived, or its copy came back). Fanned out as the
 * SSE event {@code message-status} ({@code docs/API.md} §5.24).
 */
public record DeliveryChangedEvent(Long userId, List<String> conversationKeys) {

    public DeliveryChangedEvent {
        conversationKeys = List.copyOf(conversationKeys);
    }
}

package com.emailmessenger.email;

import java.util.List;

/**
 * Published when a delivery report turned one of the user's sent messages
 * failed; fanned out as the {@code message-failed} SSE event
 * ({@code docs/API.md} §5.24).
 */
public record DeliveryFailedEvent(Long userId, List<String> conversationKeys) {

    public DeliveryFailedEvent {
        conversationKeys = List.copyOf(conversationKeys);
    }
}

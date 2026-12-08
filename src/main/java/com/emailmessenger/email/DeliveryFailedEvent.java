package com.emailmessenger.email;

import java.util.List;

/**
 * Published when an imported bounce marks one of the user's outbound messages
 * "Not delivered"; fanned out as the SSE event {@code message-status}
 * ({@code docs/API.md} §5.24).
 *
 * @param conversationKeys keys of the conversations whose messages changed
 */
public record DeliveryFailedEvent(Long userId, List<String> conversationKeys) {

    public DeliveryFailedEvent {
        conversationKeys = List.copyOf(conversationKeys);
    }
}

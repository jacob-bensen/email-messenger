package com.emailmessenger.web;

import java.util.List;

/**
 * A change to a conversation (a send, a mark-read that turned something
 * read, or a bounce for one of the user's messages), fanned out to every open stream of that user —
 * including the one that made it — as the SSE event {@link Kind#eventName()}
 * ({@code docs/API.md} §5.24).
 */
public record ConversationChangedEvent(Long userId, Kind kind, List<String> conversationKeys) {

    public enum Kind {
        SENT("message-sent"),
        READ("conversation-read"),
        /** A bounce report marked an outbound message not delivered. */
        DELIVERY_FAILED("delivery-failed");

        private final String eventName;

        Kind(String eventName) {
            this.eventName = eventName;
        }

        public String eventName() {
            return eventName;
        }
    }

    public ConversationChangedEvent {
        conversationKeys = List.copyOf(conversationKeys);
    }

    public static ConversationChangedEvent of(Long userId, Kind kind, String conversationKey) {
        return new ConversationChangedEvent(userId, kind,
                conversationKey == null ? List.of() : List.of(conversationKey));
    }
}

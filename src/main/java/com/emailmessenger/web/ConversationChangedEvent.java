package com.emailmessenger.web;

import java.util.List;

/**
 * A change the user made to a conversation (a send, or a mark-read that
 * turned something read), fanned out to every open stream of that user —
 * including the one that made it — as the SSE event {@link Kind#eventName()}
 * ({@code docs/API.md} §5.24). {@code threadIds} names the email thread a send
 * went to; a mark-read has none.
 */
public record ConversationChangedEvent(Long userId, Kind kind, List<String> conversationKeys,
                                       List<Long> threadIds) {

    public enum Kind {
        SENT("message-sent"),
        READ("conversation-read");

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
        threadIds = List.copyOf(threadIds);
    }

    static ConversationChangedEvent read(Long userId, String conversationKey) {
        return new ConversationChangedEvent(userId, Kind.READ, keys(conversationKey), List.of());
    }

    /** Like {@code new-mail}, a thread without a conversation key is not named. */
    static ConversationChangedEvent sent(Long userId, String conversationKey, Long threadId) {
        return new ConversationChangedEvent(userId, Kind.SENT, keys(conversationKey),
                conversationKey == null ? List.of() : List.of(threadId));
    }

    private static List<String> keys(String conversationKey) {
        return conversationKey == null ? List.of() : List.of(conversationKey);
    }
}

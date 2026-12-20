package com.emailmessenger.web;

import java.util.List;

/**
 * A change the user made to a conversation (a send, or a mark-read that
 * turned something read), fanned out to every open stream of that user —
 * including the one that made it — as the SSE event {@link Kind#eventName()}
 * ({@code docs/API.md} §5.24).
 *
 * @param threadIds the email thread a send was filed in (sent as
 *                  {@code threadIds} on {@code message-sent} only); empty
 *                  for a mark-read or a thread without a conversation key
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
        return new ConversationChangedEvent(userId, Kind.READ,
                conversationKey == null ? List.of() : List.of(conversationKey), List.of());
    }

    static ConversationChangedEvent sent(Long userId, String conversationKey, Long threadId) {
        return conversationKey == null
                ? new ConversationChangedEvent(userId, Kind.SENT, List.of(), List.of())
                : new ConversationChangedEvent(userId, Kind.SENT, List.of(conversationKey),
                        List.of(threadId));
    }
}

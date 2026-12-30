package com.emailmessenger.web;

import java.util.List;

/**
 * A change the user made to a conversation (a send, a mark-read that
 * turned something read, or archiving / muting), fanned out to every open stream of that user —
 * including the one that made it — as the SSE event {@link Kind#eventName()}
 * ({@code docs/API.md} §5.24).
 *
 * @param threadIds the email thread a send was filed in (one id, or none
 *                  while its thread has no conversation key), or the threads
 *                  a mark-read turned read, ascending
 */
public record ConversationChangedEvent(Long userId, Kind kind, List<String> conversationKeys,
                                       List<Long> threadIds) {

    public enum Kind {
        SENT("message-sent"),
        READ("conversation-read"),
        FILED("conversation-filed");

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

    static ConversationChangedEvent sent(Long userId, String conversationKey, Long threadId) {
        if (conversationKey == null) {
            return new ConversationChangedEvent(userId, Kind.SENT, List.of(), List.of());
        }
        return new ConversationChangedEvent(userId, Kind.SENT, List.of(conversationKey), List.of(threadId));
    }

    static ConversationChangedEvent filed(Long userId, String conversationKey) {
        return new ConversationChangedEvent(userId, Kind.FILED, List.of(conversationKey), List.of());
    }

    static ConversationChangedEvent read(Long userId, String conversationKey, List<Long> threadIds) {
        return new ConversationChangedEvent(userId, Kind.READ, List.of(conversationKey),
                threadIds.stream().sorted().toList());
    }
}

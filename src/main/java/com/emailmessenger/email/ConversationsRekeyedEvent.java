package com.emailmessenger.email;

import java.util.List;

/**
 * Published when a change to the user's own addresses gave threads other
 * conversation keys, so open clients can follow the conversation they show
 * ({@code docs/API.md} §5.24 {@code conversations-rekeyed}).
 *
 * @param moved            keys no thread has any more and where their
 *                         conversation went, sorted by {@code from}
 * @param conversationKeys sorted, distinct keys of the existing
 *                         conversations that gained or lost threads
 */
public record ConversationsRekeyedEvent(Long userId, List<Move> moved, List<String> conversationKeys) {

    public record Move(String from, String to) {}

    public ConversationsRekeyedEvent {
        moved = List.copyOf(moved);
        conversationKeys = List.copyOf(conversationKeys);
    }
}

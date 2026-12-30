package com.emailmessenger.email;

import java.util.List;

/**
 * Published after a poll (scheduled, IDLE-triggered, or manual) imports at
 * least one message for a user. Listeners fan the signal out to that user's
 * open browser tabs and API event streams ({@code docs/API.md} §5.24).
 *
 * @param conversationKeys sorted, distinct keys of the conversations the
 *                         imported messages landed in
 * @param threadIds        ascending, distinct ids of the email threads they
 *                         landed in (only threads with a conversation key)
 * @param receivedMessageIds the messages somebody sent the user, without the
 *                           user's own from the Sent folder
 */
public record NewMailEvent(Long userId, int importedCount, List<String> conversationKeys,
                           List<Long> threadIds, List<Long> receivedMessageIds) {

    public NewMailEvent {
        conversationKeys = List.copyOf(conversationKeys);
        threadIds = List.copyOf(threadIds);
        receivedMessageIds = List.copyOf(receivedMessageIds);
    }
}

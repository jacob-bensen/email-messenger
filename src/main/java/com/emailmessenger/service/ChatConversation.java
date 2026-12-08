package com.emailmessenger.service;

import java.util.List;

/**
 * A texting-style conversation: every message exchanged with one person or one
 * group (the same participant set), merged across email threads into a single
 * timeline. {@code members} are the non-owner participants — one for a 1:1
 * chat, several for a group — each carrying their latest signature for the
 * side panel. {@code runs} are the chat bubbles, grouped by thread + side.
 */
public record ChatConversation(
    String key,
    String title,
    String initials,
    List<ChatMember> members,
    long threadCount,
    List<SenderBubbleRun> runs
) {
    public int messageCount() {
        return runs.stream().mapToInt(r -> r.messages().size()).sum();
    }

    public boolean isGroup() {
        return members.size() > 1;
    }

    /**
     * The newest outbound message, under which "Sent" / "Delivered" is shown
     * (docs/API.md §5.6 display rule); null when the user sent nothing.
     */
    public Long latestOutboundMessageId() {
        for (int r = runs.size() - 1; r >= 0; r--) {
            SenderBubbleRun run = runs.get(r);
            if (run.outbound() && !run.messages().isEmpty()) {
                return run.messages().get(run.messages().size() - 1).messageId();
            }
        }
        return null;
    }

    public boolean hasSignatures() {
        return members.stream().anyMatch(ChatMember::hasSignature);
    }
}

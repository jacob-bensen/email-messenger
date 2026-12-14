package com.emailmessenger.service;

import java.util.List;
import java.util.Set;

/**
 * Stored signature history for a conversation's senders: {@code entries} are
 * the snapshots with a contact card, {@code messageIds} every message a
 * snapshot exists for (with or without a card), so those are not parsed again.
 */
public record StoredSignatures(List<SignatureHistory.Entry> entries, Set<Long> messageIds) {

    public static final StoredSignatures NONE = new StoredSignatures(List.of(), Set.of());

    boolean covers(Long messageId) {
        return messageId != null && messageIds.contains(messageId);
    }
}

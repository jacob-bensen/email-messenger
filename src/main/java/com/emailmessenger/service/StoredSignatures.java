package com.emailmessenger.service;

import com.emailmessenger.domain.Message;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Stored signature history for a conversation's senders: {@code entries} are
 * the snapshots with a contact card, {@code messageIds} every message a
 * snapshot exists for (with or without a card), so those are not parsed again;
 * {@code latestCards} each sender's (lower-cased email) newest message whose
 * stored signature has contact details, from any of the owner's mail.
 */
public record StoredSignatures(List<SignatureHistory.Entry> entries, Set<Long> messageIds,
                               Map<String, Message> latestCards) {

    public static final StoredSignatures NONE = new StoredSignatures(List.of(), Set.of(), Map.of());

    boolean covers(Long messageId) {
        return messageId != null && messageIds.contains(messageId);
    }

    Message latestCardFrom(String email) {
        return email == null ? null : latestCards.get(email.toLowerCase(Locale.ROOT));
    }
}

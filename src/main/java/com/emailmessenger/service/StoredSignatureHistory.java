package com.emailmessenger.service;

import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.StoredSignature;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The owner's stored signatures from the senders of a conversation, across all
 * their mail, as a {@link SignatureHistory} timeline (docs/API.md §5.6
 * {@code signatureChanges}, {@code members[].pastDetails}).
 */
@Service
public class StoredSignatureHistory {

    private final MessageRepository messages;

    StoredSignatureHistory(MessageRepository messages) {
        this.messages = messages;
    }

    public List<SignatureHistory.Entry> forSendersOf(User owner, List<Message> conversation) {
        Set<String> emails = new LinkedHashSet<>();
        for (Message msg : conversation) {
            if (!msg.isOutbound() && msg.getSender() != null && msg.getSender().getEmail() != null) {
                emails.add(msg.getSender().getEmail().trim().toLowerCase(Locale.ROOT));
            }
        }
        if (emails.isEmpty()) {
            return List.of();
        }
        List<SignatureHistory.Entry> entries = new ArrayList<>();
        for (StoredSignature row : messages.findStoredSignatures(owner, emails)) {
            SignatureParser.parse(row.signature(), row.senderDisplayName(), row.senderEmail())
                    .ifPresent(card -> entries.add(
                            new SignatureHistory.Entry(row.messageId(), row.sentAt(), row.senderEmail(), card)));
        }
        return entries;
    }
}

package com.emailmessenger.service;

import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.SignatureSnapshot;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.SignatureSnapshotRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Stores each inbound message's signature card at import (V41) and serves
 * the owner's history of a conversation's senders across every conversation
 * (docs/API.md §5.6 {@code signatureChanges}, {@code members[].pastDetails}).
 */
@Service
public class SignatureSnapshotService {

    private static final int MAX_TEXT = 255;

    private static final Comparator<SignatureSnapshot> NEWEST = Comparator
            .comparing(SignatureSnapshot::getSentAt).thenComparing(SignatureSnapshot::getMessageId);

    private final SignatureSnapshotRepository snapshots;
    private final MessageRepository messages;
    private final ConversationService conversationService;

    SignatureSnapshotService(SignatureSnapshotRepository snapshots, MessageRepository messages,
                             ConversationService conversationService) {
        this.snapshots = snapshots;
        this.messages = messages;
        this.conversationService = conversationService;
    }

    /** Parses and stores the signature of a saved inbound message; outbound ones are skipped. */
    @Transactional
    public void record(Message message, Long ownerId) {
        if (message.isOutbound() || message.getId() == null || message.getSender() == null) {
            return;
        }
        snapshots.save(snapshotOf(message, ownerId, conversationService.signatureCard(message)));
    }

    /**
     * The stored history of every sender of {@code conversation}'s inbound
     * messages, from all of {@code ownerId}'s mail.
     */
    @Transactional(readOnly = true)
    public StoredSignatures storedFor(Long ownerId, Collection<Message> conversation) {
        Set<String> senders = conversation.stream()
                .filter(m -> !m.isOutbound() && m.getSender() != null && m.getSender().getEmail() != null)
                .map(m -> m.getSender().getEmail().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        if (senders.isEmpty()) {
            return StoredSignatures.NONE;
        }
        List<SignatureHistory.Entry> entries = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        Map<String, SignatureSnapshot> newest = new HashMap<>();
        for (SignatureSnapshot s : snapshots.findAllFor(ownerId, senders)) {
            ids.add(s.getMessageId());
            if (s.isHasCard()) {
                entries.add(new SignatureHistory.Entry(s.getMessageId(), s.getSenderEmail(), s.getSentAt(), cardOf(s)));
                newest.merge(s.getSenderEmail(), s, (a, b) -> NEWEST.compare(a, b) >= 0 ? a : b);
            }
        }
        return new StoredSignatures(List.copyOf(entries), Set.copyOf(ids), latestCardMessages(newest));
    }

    /**
     * The messages behind each sender's newest card. Messages of the
     * conversation are already in the persistence context, so only cards
     * from other conversations cost a query.
     */
    private Map<String, Message> latestCardMessages(Map<String, SignatureSnapshot> newest) {
        if (newest.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> senderById = new HashMap<>();
        newest.forEach((email, s) -> senderById.put(s.getMessageId(), email));
        Map<String, Message> out = new HashMap<>();
        for (Message m : messages.findAllById(senderById.keySet())) {
            out.put(senderById.get(m.getId()), m);
        }
        return Map.copyOf(out);
    }

    /** Snapshots up to {@code batchSize} inbound messages that have none; returns how many. */
    @Transactional
    public int backfillBatch(int batchSize) {
        List<Message> pending = snapshots.findInboundWithoutSnapshot(PageRequest.of(0, batchSize));
        for (Message message : pending) {
            snapshots.save(snapshotOf(message, message.getThread().getOwner().getId(),
                    conversationService.signatureCard(message)));
        }
        return pending.size();
    }

    static SignatureSnapshot snapshotOf(Message message, Long ownerId, Optional<SignatureCard> card) {
        String email = message.getSender().getEmail().toLowerCase(Locale.ROOT);
        SignatureCard c = card.filter(SignatureCard::hasDetails).orElse(null);
        if (c == null) {
            return new SignatureSnapshot(message.getId(), ownerId, email, message.getSentAt(),
                    false, null, null, null, null);
        }
        String phones = c.phones().isEmpty() ? null : c.phones().stream()
                .map(p -> clean(p.label()) + "\t" + clean(p.number()) + "\t" + clean(p.tel()))
                .collect(Collectors.joining("\n"));
        String sites = c.sites().isEmpty() ? null : c.sites().stream()
                .map(SignatureSnapshotService::clean).collect(Collectors.joining("\n"));
        return new SignatureSnapshot(message.getId(), ownerId, email, message.getSentAt(), true,
                cap(c.title()), cap(c.company()), phones, sites);
    }

    static SignatureCard cardOf(SignatureSnapshot s) {
        List<SignatureCard.Phone> phones = new ArrayList<>();
        if (s.getPhones() != null) {
            for (String line : s.getPhones().split("\n")) {
                String[] parts = line.split("\t", -1);
                if (parts.length == 3 && !parts[2].isEmpty()) {
                    phones.add(new SignatureCard.Phone(parts[0].isEmpty() ? null : parts[0], parts[1], parts[2]));
                }
            }
        }
        List<String> sites = s.getSites() == null ? List.of()
                : List.of(s.getSites().split("\n")).stream().filter(x -> !x.isBlank()).toList();
        return new SignatureCard("", s.getTitle(), s.getCompany(), List.copyOf(phones), sites);
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private static String cap(String value) {
        return value == null || value.length() <= MAX_TEXT ? value : value.substring(0, MAX_TEXT);
    }
}

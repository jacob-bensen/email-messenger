package com.emailmessenger.service;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * One email thread merged into a conversation, for the thread filter
 * (docs/API.md §5.6 {@code threads}): the website's chips and the API list.
 */
public record ConversationThread(Long id, String subject, int messageCount, LocalDateTime lastSentAt,
                                 int unreadCount) {

    /** Timeline order (docs/API.md §5.6): sent-at, missing last, then id. */
    public static final Comparator<Message> TIMELINE_ORDER = Comparator
            .comparing(Message::getSentAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Message::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    /** The subject as shown on the website, without "Re:". */
    public String label() {
        return ConversationLabels.subject(subject);
    }

    /** The threads of {@code messages}, newest activity first (by each thread's newest message). */
    public static List<ConversationThread> of(List<Message> messages) {
        Map<EmailThread, Message> newest = new IdentityHashMap<>();
        Map<EmailThread, Integer> counts = new IdentityHashMap<>();
        Map<EmailThread, Integer> unread = new IdentityHashMap<>();
        for (Message msg : messages) {
            newest.merge(msg.getThread(), msg, (a, b) -> TIMELINE_ORDER.compare(a, b) >= 0 ? a : b);
            counts.merge(msg.getThread(), 1, Integer::sum);
            unread.merge(msg.getThread(), msg.getThread().countsAsUnread(msg) ? 1 : 0, Integer::sum);
        }
        List<Map.Entry<EmailThread, Message>> ordered = new ArrayList<>(newest.entrySet());
        ordered.sort(Map.Entry.<EmailThread, Message>comparingByValue(TIMELINE_ORDER).reversed());
        return ordered.stream()
                .map(e -> new ConversationThread(e.getKey().getId(), e.getKey().getSubject(),
                        counts.get(e.getKey()), e.getValue().getSentAt(), unread.get(e.getKey())))
                .toList();
    }
}

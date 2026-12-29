package com.emailmessenger.email;

import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.EmailThreadRepository.ThreadAddressRow;
import com.emailmessenger.repository.EmailThreadRepository.ThreadKeyRow;
import com.emailmessenger.service.ConversationKeyService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Recomputes the conversation key of all of an owner's threads. A key leaves
 * out the owner's own addresses ({@link OwnerAddressService}), so it goes
 * stale when a mailbox is connected or removed or the account email changes;
 * without this, old threads stay apart from new mail with the same people.
 */
@Service
public class ConversationRekeyService {

    /** Keeps the IN list well under PostgreSQL's bind-parameter limit. */
    private static final int UPDATE_BATCH = 1000;

    private final EmailThreadRepository threads;
    private final ConversationKeyService keys;
    private final OwnerAddressService ownerAddresses;
    private final ApplicationEventPublisher events;

    ConversationRekeyService(EmailThreadRepository threads,
                             ConversationKeyService keys,
                             OwnerAddressService ownerAddresses,
                             ApplicationEventPublisher events) {
        this.threads = threads;
        this.keys = keys;
        this.ownerAddresses = ownerAddresses;
        this.events = events;
    }

    /**
     * Call after the address change, in its transaction. Returns how many
     * threads got another key; publishes {@link ConversationsRekeyedEvent}
     * if any did.
     */
    @Transactional
    public int rekey(User owner) {
        // Most recently active first, so a split conversation's first new key
        // is the one its open clients should follow.
        List<ThreadKeyRow> rows = threads.findThreadKeys(owner).stream()
                .sorted(Comparator.comparing(ThreadKeyRow::getUpdatedAt)
                        .thenComparing(ThreadKeyRow::getThreadId).reversed())
                .toList();
        if (rows.isEmpty()) {
            return 0;
        }
        Set<String> own = ownerAddresses.addressesFor(owner);
        Map<Long, Set<String>> people = new HashMap<>();
        collect(people, threads.findThreadSenders(owner));
        collect(people, threads.findThreadRecipients(owner, RecipientType.BCC));

        Map<String, List<Long>> threadsByNewKey = new TreeMap<>();
        Map<String, String> firstDestination = new TreeMap<>();
        Set<String> existing = new HashSet<>();
        Set<String> touched = new TreeSet<>();
        for (ThreadKeyRow row : rows) {
            String before = row.getConversationKey();
            String after = keys.keyFor(people.getOrDefault(row.getThreadId(), Set.of()), own);
            existing.add(after);
            if (Objects.equals(before, after)) {
                continue;
            }
            threadsByNewKey.computeIfAbsent(after, k -> new ArrayList<>()).add(row.getThreadId());
            touched.add(after);
            if (before != null) {
                touched.add(before);
                firstDestination.putIfAbsent(before, after);
            }
        }
        if (threadsByNewKey.isEmpty()) {
            return 0;
        }

        int changed = 0;
        for (Map.Entry<String, List<Long>> entry : threadsByNewKey.entrySet()) {
            List<Long> ids = entry.getValue();
            for (int i = 0; i < ids.size(); i += UPDATE_BATCH) {
                changed += threads.updateConversationKey(entry.getKey(),
                        ids.subList(i, Math.min(i + UPDATE_BATCH, ids.size())));
            }
        }

        touched.retainAll(existing);
        List<ConversationsRekeyedEvent.Move> moved = firstDestination.entrySet().stream()
                .filter(e -> !existing.contains(e.getKey()))
                .map(e -> new ConversationsRekeyedEvent.Move(e.getKey(), e.getValue()))
                .toList();
        events.publishEvent(new ConversationsRekeyedEvent(owner.getId(), moved, List.copyOf(touched)));
        return changed;
    }

    private static void collect(Map<Long, Set<String>> people, List<ThreadAddressRow> rows) {
        for (ThreadAddressRow row : rows) {
            people.computeIfAbsent(row.getThreadId(), id -> new HashSet<>()).add(row.getEmail());
        }
    }
}

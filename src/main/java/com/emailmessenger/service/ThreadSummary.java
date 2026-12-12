package com.emailmessenger.service;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * One email thread of a merged conversation, for the thread filter chips
 * (docs/API.md §5.6 {@code threads}). {@code lastSentAt} is the newest message's
 * send time (null when none has one).
 */
public record ThreadSummary(Long id, String subject, int messageCount, LocalDateTime lastSentAt) {

    /** UTC epoch millis of {@link #lastSentAt()}, for client-side local-time rendering. */
    public Long lastSentAtEpochMilli() {
        return lastSentAt == null ? null : lastSentAt.toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    /**
     * The threads of {@code timeline} (oldest first), ordered by where each
     * thread's newest message sits in it, newest first.
     */
    static List<ThreadSummary> of(List<Message> timeline) {
        Map<EmailThread, int[]> counts = new IdentityHashMap<>();
        Map<EmailThread, LocalDateTime> latest = new IdentityHashMap<>();
        List<EmailThread> newestFirst = new ArrayList<>();
        for (int i = timeline.size() - 1; i >= 0; i--) {
            Message msg = timeline.get(i);
            EmailThread thread = msg.getThread();
            int[] count = counts.get(thread);
            if (count == null) {
                counts.put(thread, new int[] {1});
                newestFirst.add(thread);
            } else {
                count[0]++;
            }
            LocalDateTime sentAt = msg.getSentAt();
            if (sentAt != null) {
                latest.merge(thread, sentAt, (a, b) -> a.isAfter(b) ? a : b);
            }
        }
        List<ThreadSummary> out = new ArrayList<>(newestFirst.size());
        for (EmailThread t : newestFirst) {
            out.add(new ThreadSummary(t.getId(), t.getSubject(), counts.get(t)[0], latest.get(t)));
        }
        return Collections.unmodifiableList(out);
    }
}

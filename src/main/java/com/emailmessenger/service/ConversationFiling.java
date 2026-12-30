package com.emailmessenger.service;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/**
 * Whether a conversation is archived (out of the main list) or muted (no
 * notifications), docs/API.md §5.28. New mail brings an archived conversation
 * back unless it is muted.
 */
@Service
public class ConversationFiling {

    private final EmailThreadRepository threads;

    ConversationFiling(EmailThreadRepository threads) {
        this.threads = threads;
    }

    /** {@code null} leaves that part as it is. False when the owner has no such conversation. */
    @Transactional
    public boolean set(User owner, String conversationKey, Boolean archived, Boolean muted) {
        int found = 0;
        if (archived != null) {
            found += threads.updateArchived(owner, conversationKey, archived);
        }
        if (muted != null) {
            found += threads.updateMuted(owner, conversationKey, muted);
        }
        return found > 0;
    }

    /**
     * Call after a message was added to {@code thread} and its conversation
     * key set, in the same transaction. {@code previousKey} is the key before.
     */
    @Transactional
    public void messageAdded(EmailThread thread, String previousKey) {
        String key = thread.getConversationKey();
        if (key == null) {
            return;
        }
        List<EmailThread> others = threads.findThreadsByConversationKey(thread.getOwner(), key).stream()
                .filter(t -> !Objects.equals(t.getId(), thread.getId()))
                .toList();
        // A thread that joins another conversation (somebody was added to it)
        // takes over how that one is filed.
        boolean joined = !others.isEmpty() && !key.equals(previousKey);
        boolean muted = others.stream().anyMatch(EmailThread::isMuted) || (!joined && thread.isMuted());
        thread.setMuted(muted);
        if (!muted) {
            thread.setArchived(false);
            others.forEach(t -> t.setArchived(false));
        } else if (joined) {
            thread.setArchived(others.stream().allMatch(EmailThread::isArchived));
        }
    }
}

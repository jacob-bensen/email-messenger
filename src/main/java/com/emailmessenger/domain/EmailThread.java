package com.emailmessenger.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * {@code DynamicUpdate}: an import that adds a message must not write back a
 * stale {@code muted} / {@code archived} over a change made meanwhile.
 */
@Entity
@DynamicUpdate
@Table(name = "email_threads")
public class EmailThread {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false, length = 998)
    private String subject;

    @Column(name = "root_message_id", length = 998)
    private String rootMessageId;

    // Groups threads into a texting-style conversation by the set of people
    // involved: a hash of the sorted, lowercased non-owner participant emails
    // (sender + To/Cc across the thread's messages). Recomputed whenever a
    // message is added — see ConversationKeyService.
    @Column(name = "conversation_key", length = 64)
    private String conversationKey;

    @Column(name = "message_count", nullable = false)
    private int messageCount = 0;

    @Column(nullable = false)
    private boolean unread = true;

    // The newest message id held when the thread was last marked read; while
    // unread, received messages after it are its unread count (docs/API.md §5.6).
    @Column(name = "read_through_message_id")
    private Long readThroughMessageId;

    // Both cover the whole conversation: see ConversationFiling.
    @Column(nullable = false)
    private boolean archived = false;

    @Column(nullable = false)
    private boolean muted = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "thread", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sentAt ASC")
    private List<Message> messages = new ArrayList<>();

    protected EmailThread() {}

    public EmailThread(User owner, String subject, String rootMessageId) {
        this.owner = owner;
        this.subject = subject;
        this.rootMessageId = rootMessageId;
    }

    @PrePersist
    void prePersist() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now(ZoneOffset.UTC);
    }

    public void addMessage(Message message) {
        addMessage(message, true);
    }

    /**
     * Adds a message, optionally flagging the thread unread. Received mail flags
     * it unread; the owner's own imported sent mail does not.
     */
    public void addMessage(Message message, boolean flagUnread) {
        messages.add(message);
        messageCount = messages.size();
        updatedAt = LocalDateTime.now(ZoneOffset.UTC);
        if (flagUnread) {
            unread = true;
        }
    }

    public boolean isArchived() { return archived; }
    public boolean isMuted() { return muted; }
    public void setArchived(boolean archived) { this.archived = archived; }
    public void setMuted(boolean muted) { this.muted = muted; }

    public void markRead() {
        this.unread = false;
        messages.stream().map(Message::getId).filter(Objects::nonNull)
                .max(Long::compare)
                .ifPresent(id -> readThroughMessageId = id);
    }

    /**
     * Received messages since the thread was last marked read (all of them when
     * it never was); 0 while it is read. docs/API.md §5.6 {@code unreadCount}.
     */
    public boolean countsAsUnread(Message message) {
        return unread && !message.isOutbound()
                && (readThroughMessageId == null || (message.getId() != null && message.getId() > readThroughMessageId));
    }

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public String getSubject() { return subject; }
    public String getRootMessageId() { return rootMessageId; }
    public String getConversationKey() { return conversationKey; }
    public void setConversationKey(String conversationKey) { this.conversationKey = conversationKey; }
    public int getMessageCount() { return messageCount; }
    public boolean isUnread() { return unread; }
    public Long getReadThroughMessageId() { return readThroughMessageId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public List<Message> getMessages() { return Collections.unmodifiableList(messages); }
}

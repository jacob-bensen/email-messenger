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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Entity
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

    @Column(name = "seen_message_count", nullable = false)
    private int seenMessageCount = 0;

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
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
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
        updatedAt = LocalDateTime.now();
        if (flagUnread) {
            unread = true;
        }
    }

    /** Marks the thread read and every message so far seen (docs/API.md §5.6 {@code newCount}). */
    public void markRead() {
        this.unread = false;
        this.seenMessageCount = messageCount;
    }

    /** Messages added since the thread was last marked read. */
    public int getNewMessageCount() {
        return Math.max(0, messageCount - seenMessageCount);
    }

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public String getSubject() { return subject; }
    public String getRootMessageId() { return rootMessageId; }
    public String getConversationKey() { return conversationKey; }
    public void setConversationKey(String conversationKey) { this.conversationKey = conversationKey; }
    public int getMessageCount() { return messageCount; }
    public boolean isUnread() { return unread; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public List<Message> getMessages() { return Collections.unmodifiableList(messages); }
}

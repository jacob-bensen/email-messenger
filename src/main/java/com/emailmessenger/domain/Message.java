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
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

@Entity
@Table(name = "messages")
public class Message {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "thread_id", nullable = false)
    private EmailThread thread;

    @Column(name = "message_id_header", unique = true, length = 998)
    private String messageIdHeader;

    @Column(name = "in_reply_to", length = 998)
    private String inReplyTo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id", nullable = false)
    private Participant sender;

    @Column(length = 998)
    private String subject;

    @Column(name = "body_plain", columnDefinition = "TEXT")
    private String bodyPlain;

    @Column(name = "body_html", columnDefinition = "TEXT")
    private String bodyHtml;

    @Column(name = "sent_at", nullable = false)
    private LocalDateTime sentAt;

    // True for replies the user sent from ConexusMail (rendered as "you" in the
    // chat); false for messages imported over IMAP.
    @Column(nullable = false)
    private boolean outbound = false;

    @Column(name = "delivery_failed_at")
    private LocalDateTime deliveryFailedAt;

    // Comma-separated, lower-cased; addresses cannot contain a bare comma.
    @Column(name = "delivery_failed_recipients", length = 2000)
    private String deliveryFailedRecipients;

    @Column(name = "delivery_failure_reason", length = 500)
    private String deliveryFailureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @OneToMany(mappedBy = "message", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<MessageRecipient> recipients = new ArrayList<>();

    @OneToMany(mappedBy = "message", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Attachment> attachments = new ArrayList<>();

    protected Message() {}

    public Message(EmailThread thread, Participant sender, String subject,
                   String bodyPlain, String bodyHtml, LocalDateTime sentAt) {
        this.thread = thread;
        this.sender = sender;
        this.subject = subject;
        this.bodyPlain = bodyPlain;
        this.bodyHtml = bodyHtml;
        this.sentAt = sentAt;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    public void addRecipient(Participant participant, RecipientType type) {
        recipients.add(new MessageRecipient(this, participant, type));
    }

    public void addAttachment(Attachment attachment) {
        attachments.add(attachment);
    }

    public Long getId() { return id; }
    public EmailThread getThread() { return thread; }
    public String getMessageIdHeader() { return messageIdHeader; }
    public String getInReplyTo() { return inReplyTo; }
    public Participant getSender() { return sender; }
    public String getSubject() { return subject; }
    public String getBodyPlain() { return bodyPlain; }
    public String getBodyHtml() { return bodyHtml; }
    public LocalDateTime getSentAt() { return sentAt; }
    public boolean isOutbound() { return outbound; }
    public void markOutbound() { this.outbound = true; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public List<MessageRecipient> getRecipients() { return Collections.unmodifiableList(recipients); }
    public List<Attachment> getAttachments() { return Collections.unmodifiableList(attachments); }

    public LocalDateTime getDeliveryFailedAt() { return deliveryFailedAt; }
    public String getDeliveryFailureReason() { return deliveryFailureReason; }

    public List<String> getDeliveryFailedRecipients() {
        if (deliveryFailedRecipients == null || deliveryFailedRecipients.isEmpty()) return List.of();
        return List.of(deliveryFailedRecipients.split(","));
    }

    /**
     * Records a bounce for this message. Recipients accumulate across bounces
     * (one per failed recipient is common); the reason is the latest one.
     */
    public void recordDeliveryFailure(List<String> recipients, String reason, LocalDateTime at) {
        LinkedHashSet<String> merged = new LinkedHashSet<>(getDeliveryFailedRecipients());
        for (String r : recipients) {
            String normalized = r.strip().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty() && !normalized.contains(",")) merged.add(normalized);
        }
        String joined = String.join(",", merged);
        while (joined.length() > 2000 && merged.size() > 1) {
            merged.remove(merged.getLast());
            joined = String.join(",", merged);
        }
        this.deliveryFailedRecipients = joined.length() > 2000 ? null : joined;
        if (reason != null && !reason.isBlank()) {
            String r = reason.strip();
            this.deliveryFailureReason = r.length() > 500 ? r.substring(0, 500) : r;
        }
        this.deliveryFailedAt = at;
    }

    public void setMessageIdHeader(String messageIdHeader) { this.messageIdHeader = messageIdHeader; }
    public void setInReplyTo(String inReplyTo) { this.inReplyTo = inReplyTo; }
}

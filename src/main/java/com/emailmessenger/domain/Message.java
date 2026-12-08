package com.emailmessenger.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
import java.util.List;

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

    // Null for received mail; SENT for outbound until a bounce marks it FAILED.
    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", length = 16)
    private DeliveryStatus deliveryStatus;

    @Column(name = "delivery_error", length = 1000)
    private String deliveryError;

    // Comma-separated lower-case addresses.
    @Column(name = "delivery_failed_recipients", length = 2000)
    private String deliveryFailedRecipients;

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
    public void markOutbound() {
        this.outbound = true;
        if (deliveryStatus == null) {
            deliveryStatus = DeliveryStatus.SENT;
        }
    }

    /**
     * Records a bounce for this outbound message. {@code error} is cut to the
     * column size and recipients beyond the column size are dropped.
     */
    public void markDeliveryFailed(String error, List<String> failedRecipients) {
        this.deliveryStatus = DeliveryStatus.FAILED;
        this.deliveryError = error == null || error.isBlank() ? null
                : error.length() > 1000 ? error.substring(0, 1000) : error;
        StringBuilder joined = new StringBuilder();
        for (String recipient : failedRecipients) {
            if (joined.length() + recipient.length() + 1 > 2000) break;
            if (!joined.isEmpty()) joined.append(',');
            joined.append(recipient);
        }
        this.deliveryFailedRecipients = joined.isEmpty() ? null : joined.toString();
    }

    public DeliveryStatus getDeliveryStatus() { return deliveryStatus; }
    public String getDeliveryError() { return deliveryError; }

    public List<String> getDeliveryFailedRecipients() {
        return deliveryFailedRecipients == null ? List.of()
                : List.of(deliveryFailedRecipients.split(","));
    }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public List<MessageRecipient> getRecipients() { return Collections.unmodifiableList(recipients); }
    public List<Attachment> getAttachments() { return Collections.unmodifiableList(attachments); }

    public void setMessageIdHeader(String messageIdHeader) { this.messageIdHeader = messageIdHeader; }
    public void setInReplyTo(String inReplyTo) { this.inReplyTo = inReplyTo; }
}

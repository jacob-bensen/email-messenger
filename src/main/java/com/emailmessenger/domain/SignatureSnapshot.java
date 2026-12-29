package com.emailmessenger.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * One inbound message's signature read into contact fields at import (V41).
 * {@code hasCard} false means the message was parsed and had no contact
 * details. Phones are stored as "label\tnumber\ttel" lines, sites one per line.
 */
@Entity
@Table(name = "signature_snapshots")
public class SignatureSnapshot {

    @Id
    @Column(name = "message_id")
    private Long messageId;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "sender_email", nullable = false, length = 320)
    private String senderEmail;

    @Column(name = "sent_at", nullable = false)
    private LocalDateTime sentAt;

    @Column(name = "has_card", nullable = false)
    private boolean hasCard;

    @Column(length = 255)
    private String title;

    @Column(length = 255)
    private String company;

    @Column(columnDefinition = "TEXT")
    private String phones;

    @Column(columnDefinition = "TEXT")
    private String sites;

    protected SignatureSnapshot() {}

    public SignatureSnapshot(Long messageId, Long ownerId, String senderEmail, LocalDateTime sentAt,
                             boolean hasCard, String title, String company, String phones, String sites) {
        this.messageId = messageId;
        this.ownerId = ownerId;
        this.senderEmail = senderEmail;
        this.sentAt = sentAt;
        this.hasCard = hasCard;
        this.title = title;
        this.company = company;
        this.phones = phones;
        this.sites = sites;
    }

    public Long getMessageId() { return messageId; }
    public Long getOwnerId() { return ownerId; }
    public String getSenderEmail() { return senderEmail; }
    public LocalDateTime getSentAt() { return sentAt; }
    public boolean isHasCard() { return hasCard; }
    public String getTitle() { return title; }
    public String getCompany() { return company; }
    public String getPhones() { return phones; }
    public String getSites() { return sites; }
}

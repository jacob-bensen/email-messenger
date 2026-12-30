package com.emailmessenger.domain;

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
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * Somebody on an owner's mail: one row per owner and address, so names never
 * cross users. {@code DynamicUpdate}: an import that saves the name it read
 * must not write back a stale {@code given_name} over a rename made meanwhile.
 */
@Entity
@DynamicUpdate
@Table(name = "participants")
public class Participant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, updatable = false)
    private User owner;

    @Column(nullable = false, length = 254)
    private String email;

    /** The name read from mail; {@link #givenName} is shown instead when set. */
    @Column(name = "display_name")
    private String mailName;

    /** The name the owner typed (docs/API.md §5.27). */
    @Column(name = "given_name", length = 100)
    private String givenName;

    @Enumerated(EnumType.STRING)
    @Column(name = "name_source", length = 16)
    private NameSource nameSource;

    @Column(name = "name_sent_at")
    private LocalDateTime nameSentAt;

    /** Load the pictures in their mail without asking. */
    @Column(name = "pictures_allowed", nullable = false)
    private boolean picturesAllowed = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Participant() {}

    public Participant(User owner, String email, String mailName) {
        this.owner = owner;
        this.email = email;
        this.mailName = mailName;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now(ZoneOffset.UTC);
    }

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public String getEmail() { return email; }
    public String getMailName() { return mailName; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public boolean isPicturesAllowed() { return picturesAllowed; }
    public void setPicturesAllowed(boolean allowed) { this.picturesAllowed = allowed; }

    /** What the owner sees them called: the typed name, else the one from mail; may be null. */
    public String getDisplayName() { return isRenamed() ? givenName : mailName; }

    public boolean isRenamed() {
        return givenName != null;
    }

    /** {@code null} goes back to the name from mail. */
    public void rename(String givenName) {
        this.givenName = givenName;
    }

    public boolean hasMailName() {
        return mailName != null && !mailName.isBlank();
    }

    public boolean isMailNameFromSignature() {
        return hasMailName() && nameSource == NameSource.SIGNATURE;
    }

    /** Whether the name shown is one read from their signature. */
    public boolean isNamedFromSignature() {
        return !isRenamed() && isMailNameFromSignature();
    }

    /** Takes the name of mail they sent, unless a newer one of theirs gave the current name. */
    public void nameFromSender(String name, LocalDateTime sentAt) {
        if (nameSource == NameSource.SENDER && nameSentAt != null
                && (sentAt == null || sentAt.isBefore(nameSentAt))) {
            return;
        }
        nameFrom(NameSource.SENDER, name);
        nameSentAt = sentAt;
    }

    public void nameFrom(NameSource source, String name) {
        mailName = name;
        nameSource = source;
    }
}

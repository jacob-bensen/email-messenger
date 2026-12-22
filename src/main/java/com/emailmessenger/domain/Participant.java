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
import java.time.LocalDateTime;

/** Somebody on an owner's mail: one row per owner and address, so names never cross users. */
@Entity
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

    @Column(name = "display_name")
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(name = "name_source", length = 16)
    private NameSource nameSource;

    @Column(name = "name_sent_at")
    private LocalDateTime nameSentAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Participant() {}

    public Participant(User owner, String email, String displayName) {
        this.owner = owner;
        this.email = email;
        this.displayName = displayName;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public String getEmail() { return email; }
    public String getDisplayName() { return displayName; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    public boolean isNamed() {
        return displayName != null && !displayName.isBlank();
    }

    public boolean isNamedFromSignature() {
        return isNamed() && nameSource == NameSource.SIGNATURE;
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
        displayName = name;
        nameSource = source;
    }

    /**
     * Returns 1–2 uppercase initials for avatar fallback.
     * "Alice Bob" → "AB", "alice@test.com" → "A", "Charlie" → "C".
     */
    public String initials() {
        String name = (displayName != null && !displayName.isBlank()) ? displayName : email;
        // For bare email addresses, use only the local part before @
        if (!name.contains(" ") && name.contains("@")) {
            name = name.substring(0, name.indexOf('@'));
        }
        String[] parts = name.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isBlank()) return "?";
        if (parts.length >= 2 && !parts[1].isBlank()) {
            return (parts[0].substring(0, 1) + parts[1].substring(0, 1)).toUpperCase();
        }
        return parts[0].substring(0, 1).toUpperCase();
    }
}

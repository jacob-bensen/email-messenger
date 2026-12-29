package com.emailmessenger.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Set;

@Entity
@Table(name = "attachments")
public class Attachment {

    private static final Set<String> PICTURE_TYPES =
            Set.of("image/png", "image/jpeg", "image/gif", "image/webp");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "message_id", nullable = false)
    private Message message;

    @Column(nullable = false, length = 255)
    private String filename;

    @Column(name = "mime_type", length = 127)
    private String mimeType;

    @Column(name = "size_bytes")
    private Long sizeBytes;

    @Column(name = "blob_ref", length = 2048)
    private String blobRef;

    @Column(name = "content_stored", nullable = false)
    private boolean contentStored;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Attachment() {}

    public Attachment(Message message, String filename, String mimeType, Long sizeBytes, String blobRef) {
        this.message = message;
        this.filename = filename;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.blobRef = blobRef;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now(ZoneOffset.UTC);
    }

    public Long getId() { return id; }
    public Message getMessage() { return message; }
    public String getFilename() { return filename; }
    public String getMimeType() { return mimeType; }
    public Long getSizeBytes() { return sizeBytes; }
    public String getBlobRef() { return blobRef; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public boolean isContentStored() { return contentStored; }

    /** A kept picture in a format every browser shows (not SVG or HEIC). */
    public boolean isPicture() {
        return contentStored && mimeType != null
                && PICTURE_TYPES.contains(mimeType.trim().toLowerCase(Locale.ROOT));
    }

    public void markContentStored(long storedSizeBytes) {
        contentStored = true;
        sizeBytes = storedSizeBytes;
    }
}

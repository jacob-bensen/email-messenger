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
import jakarta.persistence.Transient;
import java.time.LocalDateTime;

@Entity
@Table(name = "attachments")
public class Attachment {

    /** {@code blob_ref} of an attachment whose bytes are in {@code attachment_contents}. */
    public static final String STORED_IN_DB = "db";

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

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    // Bytes waiting to be written by AttachmentStore once this row has an id.
    @Transient
    private byte[] pendingContent;

    protected Attachment() {}

    /** {@code content} null = metadata only (too large to store, or unreadable). */
    public Attachment(Message message, String filename, String mimeType, Long sizeBytes, byte[] content) {
        this.message = message;
        this.filename = filename;
        this.mimeType = mimeType;
        this.sizeBytes = content != null ? Long.valueOf(content.length) : sizeBytes;
        this.blobRef = content != null ? STORED_IN_DB : null;
        this.pendingContent = content;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public Message getMessage() { return message; }
    public String getFilename() { return filename; }
    public String getMimeType() { return mimeType; }
    public Long getSizeBytes() { return sizeBytes; }
    public String getBlobRef() { return blobRef; }
    public boolean isStored() { return STORED_IN_DB.equals(blobRef); }

    public byte[] takePendingContent() {
        byte[] content = pendingContent;
        pendingContent = null;
        return content;
    }
    public LocalDateTime getCreatedAt() { return createdAt; }
}

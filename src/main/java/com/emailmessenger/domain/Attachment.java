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
import java.util.Locale;
import java.util.Set;

@Entity
@Table(name = "attachments")
public class Attachment {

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

    /** Largest file whose bytes are kept (docs/API.md §5.25); bigger ones stay metadata only. */
    public static final int MAX_STORED_BYTES = 10 * 1024 * 1024;

    /**
     * Marks this attachment downloadable and returns the content row to
     * persist once the attachment has an id, or null when {@code bytes} is
     * missing or over {@link #MAX_STORED_BYTES}.
     */
    public AttachmentContent storeContent(byte[] bytes) {
        if (bytes == null || bytes.length > MAX_STORED_BYTES) {
            return null;
        }
        contentStored = true;
        return new AttachmentContent(this, bytes);
    }

    /** Stored raster images, served inline so clients can show them (docs/API.md §5.25). */
    public boolean isInlineImage() {
        return contentStored && mimeType != null && INLINE_IMAGE_TYPES.contains(mimeType.toLowerCase(Locale.ROOT));
    }

    public static final Set<String> INLINE_IMAGE_TYPES =
            Set.of("image/png", "image/jpeg", "image/gif", "image/webp");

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
    public boolean isContentStored() { return contentStored; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}

package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.AttachmentContent;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.AttachmentContentRepository;
import com.emailmessenger.repository.AttachmentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps attachment bytes (docs/API.md §5.25) and serves them back to their
 * owner. Shared by the import, the website's sends, the website download link
 * and the API download endpoint.
 */
@Service
public class AttachmentStorage {

    public static final long DEFAULT_MAX_STORED_BYTES = 10L * 1024 * 1024;

    private final AttachmentRepository attachments;
    private final AttachmentContentRepository contents;
    private final long maxStoredBytes;

    AttachmentStorage(AttachmentRepository attachments, AttachmentContentRepository contents,
                      @Value("${attachments.max-stored-bytes:" + DEFAULT_MAX_STORED_BYTES + "}")
                      long maxStoredBytes) {
        this.attachments = attachments;
        this.contents = contents;
        this.maxStoredBytes = maxStoredBytes;
    }

    public long maxStoredBytes() { return maxStoredBytes; }

    /**
     * Stores {@code content} for an already-persisted attachment. Content that is
     * missing or over the cap is dropped, leaving the attachment metadata-only.
     */
    public void store(Attachment attachment, byte[] content) {
        if (content == null || content.length > maxStoredBytes) {
            return;
        }
        attachment.markStored(content.length);
        contents.save(new AttachmentContent(attachment, content));
    }

    @Transactional(readOnly = true)
    public Download find(User owner, long attachmentId) {
        Attachment attachment = attachments.findByIdAndOwner(attachmentId, owner).orElse(null);
        if (attachment == null) {
            return new Download.NotFound();
        }
        if (!attachment.isDownloadable()) {
            return new Download.NotStored();
        }
        return contents.findById(attachment.getId())
                .<Download>map(c -> new Download.Found(
                        attachment.getFilename(), attachment.getMimeType(), c.getContent()))
                .orElseGet(Download.NotStored::new);
    }

    public sealed interface Download {
        record Found(String filename, String mimeType, byte[] content) implements Download {}
        record NotStored() implements Download {}
        record NotFound() implements Download {}
    }
}

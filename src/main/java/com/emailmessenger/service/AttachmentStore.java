package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.AttachmentContent;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.AttachmentContentRepository;
import com.emailmessenger.repository.AttachmentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Keeps attachment bytes so the website ({@code GET /chats/attachments/{id}})
 * and the API ({@code GET /api/v1/attachments/{id}}) can serve them. Files over
 * {@code attachments.max-stored-bytes} keep their metadata chip only.
 */
@Service
public class AttachmentStore {

    /** An attachment added to a not-yet-saved message, with the bytes to store once it has an id. */
    public record Pending(Attachment attachment, byte[] content) {}

    public record Download(String filename, String mimeType, byte[] content) {}

    private final AttachmentRepository attachments;
    private final AttachmentContentRepository contents;
    private final long maxStoredBytes;

    AttachmentStore(AttachmentRepository attachments, AttachmentContentRepository contents,
                    @Value("${attachments.max-stored-bytes:10485760}") long maxStoredBytes) {
        this.attachments = attachments;
        this.contents = contents;
        this.maxStoredBytes = maxStoredBytes;
    }

    public long maxStoredBytes() {
        return maxStoredBytes;
    }

    /**
     * Adds an attachment to {@code message}. {@code content} may be null (bytes
     * unavailable or over the cap); {@code sizeBytes} is used only then.
     */
    public Pending attach(Message message, String filename, String mimeType, Long sizeBytes, byte[] content) {
        byte[] kept = content != null && content.length <= maxStoredBytes ? content : null;
        Long size = content != null ? Long.valueOf(content.length) : sizeBytes;
        Attachment attachment = new Attachment(message, filename, mimeType, size,
                kept != null ? Attachment.STORED_IN_DB : null);
        message.addAttachment(attachment);
        return new Pending(attachment, kept);
    }

    /** Call after the message (and so its attachments) has been persisted. */
    @Transactional
    public void saveContents(List<Pending> pending) {
        for (Pending p : pending) {
            if (p.content() != null) {
                contents.save(new AttachmentContent(p.attachment().getId(), p.content()));
            }
        }
    }

    /** The attachment's bytes, if it belongs to {@code owner} and they were stored. */
    @Transactional(readOnly = true)
    public Optional<Download> download(User owner, long attachmentId) {
        return attachments.findByIdAndOwner(attachmentId, owner)
                .filter(Attachment::isDownloadable)
                .flatMap(a -> contents.findById(a.getId())
                        .map(c -> new Download(a.getFilename(), a.getMimeType(), c.getContent())));
    }
}

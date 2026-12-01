package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.AttachmentContent;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.AttachmentContentRepository;
import com.emailmessenger.repository.AttachmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Stores attachment bytes for imported and sent mail and serves them back to
 * their owner — the one path behind the website's {@code /attachments/{id}}
 * and the API's {@code GET /api/v1/attachments/{id}} (docs/API.md §5.25).
 */
@Service
public class AttachmentStore {

    /** Larger attachments keep their metadata but no bytes (not downloadable). */
    public static final int MAX_STORED_BYTES = 10 * 1024 * 1024;

    private final AttachmentRepository attachments;
    private final AttachmentContentRepository contents;

    AttachmentStore(AttachmentRepository attachments, AttachmentContentRepository contents) {
        this.attachments = attachments;
        this.contents = contents;
    }

    /** The bytes to keep for an attachment, or {@code null} when they are not stored. */
    public static byte[] storable(byte[] content) {
        return content != null && content.length <= MAX_STORED_BYTES ? content : null;
    }

    /** Writes the bytes of a just-persisted message's attachments (they must have ids). */
    @Transactional
    public void saveContents(Message saved) {
        for (Attachment attachment : saved.getAttachments()) {
            byte[] content = attachment.takePendingContent();
            if (content != null) {
                contents.save(new AttachmentContent(attachment.getId(), content));
            }
        }
    }

    /**
     * The attachment's bytes for its owner. Empty when the id is unknown, belongs
     * to another user, or its bytes were never stored — callers answer 404 for all
     * three alike.
     */
    @Transactional(readOnly = true)
    public Optional<AttachmentDownload> download(User owner, long attachmentId) {
        return attachments.findOwned(attachmentId, owner)
                .filter(Attachment::isStored)
                .flatMap(a -> contents.findById(a.getId())
                        .map(c -> new AttachmentDownload(a.getFilename(), a.getMimeType(), c.getContent())));
    }
}

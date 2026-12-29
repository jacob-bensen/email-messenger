package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.AttachmentContent;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.AttachmentRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Stores attachment bytes next to their metadata and serves them back to the
 * attachment's owner. The website ({@code /attachments/{id}}) and the API
 * ({@code /api/v1/attachments/{id}}) both download through here.
 */
@Service
public class AttachmentContentService {

    public record Download(String filename, String mimeType, byte[] content) {}

    private final AttachmentRepository attachments;
    private final long maxStoredBytes;

    @PersistenceContext
    private EntityManager em;

    AttachmentContentService(AttachmentRepository attachments,
                             @Value("${attachments.max-stored-bytes:10485760}") long maxStoredBytes) {
        this.attachments = attachments;
        this.maxStoredBytes = maxStoredBytes;
    }

    /** Files larger than this keep metadata only. */
    public long maxStoredBytes() {
        return maxStoredBytes;
    }

    /**
     * Stores {@code content} for an already-persisted attachment, unless it is
     * missing or over the cap. Must run inside the transaction that saved it.
     */
    @Transactional
    public void store(Attachment attachment, byte[] content) {
        if (content == null || content.length > maxStoredBytes || attachment.getId() == null) {
            return;
        }
        em.persist(new AttachmentContent(attachment.getId(), content));
        attachment.markContentStored(content.length);
    }

    /** The stored bytes of an attachment the caller already resolved for its owner. */
    @Transactional(readOnly = true)
    public Optional<byte[]> contentOf(Attachment attachment) {
        if (!attachment.isContentStored()) {
            return Optional.empty();
        }
        return Optional.ofNullable(em.find(AttachmentContent.class, attachment.getId()))
                .map(AttachmentContent::getContent);
    }

    /** The attachment's bytes, when it is {@code owner}'s and its content was stored. */
    @Transactional(readOnly = true)
    public Optional<Download> download(User owner, Long attachmentId) {
        return attachments.findByIdAndOwner(attachmentId, owner)
                .filter(Attachment::isContentStored)
                .flatMap(a -> Optional.ofNullable(em.find(AttachmentContent.class, a.getId()))
                        .map(c -> new Download(a.getFilename(), a.getMimeType(), c.getContent())));
    }
}

package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.repository.AttachmentContentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Serves stored attachment bytes to their owner, for both the website's
 * {@code /attachments/{id}} and the API's {@code /api/v1/attachments/{id}}
 * (docs/API.md §5.25).
 */
@Service
public class AttachmentDownloadService {

    /**
     * Types served as themselves; anything else (notably HTML and SVG, which
     * would run on our origin) goes out as {@code application/octet-stream}.
     */
    private static final Set<String> SERVED_AS_IS = Set.of(
            "image/png", "image/jpeg", "image/gif", "image/webp",
            "application/pdf", "text/plain", "text/csv");

    public record AttachmentDownload(String filename, String contentType, boolean inline, byte[] content) {}

    private final AttachmentContentRepository contentRepo;

    AttachmentDownloadService(AttachmentContentRepository contentRepo) {
        this.contentRepo = contentRepo;
    }

    /** The attachment's bytes, or empty when it is not the owner's or was never stored. */
    @Transactional(readOnly = true)
    public Optional<AttachmentDownload> find(long ownerId, long attachmentId) {
        return contentRepo.findOwned(attachmentId, ownerId).map(content -> {
            Attachment attachment = content.getAttachment();
            return new AttachmentDownload(attachment.getFilename(), servedType(attachment.getMimeType()),
                    attachment.isInlineImage(), content.getContent());
        });
    }

    static String servedType(String mimeType) {
        if (mimeType == null) {
            return "application/octet-stream";
        }
        String type = mimeType.toLowerCase(Locale.ROOT);
        return SERVED_AS_IS.contains(type) ? type : "application/octet-stream";
    }
}

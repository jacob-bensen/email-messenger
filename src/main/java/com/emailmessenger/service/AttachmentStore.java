package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.AttachmentContent;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.AttachmentContentRepository;
import com.emailmessenger.repository.AttachmentRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

/**
 * Attachment bytes (docs/API.md §5.25), shared by the website's
 * {@code /attachments/{id}} and the API's download endpoint. Bytes live in the
 * database ({@code attachment_contents}); {@link Attachment#isStored()} marks
 * the rows that have them.
 */
@Service
public class AttachmentStore {

    public static final int MAX_STORED_BYTES = 10 * 1024 * 1024;
    public static final String DB_REF = "db";

    private final AttachmentRepository attachments;
    private final AttachmentContentRepository contents;

    AttachmentStore(AttachmentRepository attachments, AttachmentContentRepository contents) {
        this.attachments = attachments;
        this.contents = contents;
    }

    public static boolean storable(byte[] content) {
        return content != null && content.length <= MAX_STORED_BYTES;
    }

    /** The blob ref to create an {@link Attachment} with, so it is marked stored before it is persisted. */
    public static String refFor(byte[] content) {
        return storable(content) ? DB_REF : null;
    }

    /** Saves the bytes of an already-persisted attachment created with {@link #refFor}. */
    @Transactional
    public void save(Attachment attachment, byte[] content) {
        if (attachment.isStored() && storable(content)) {
            contents.save(new AttachmentContent(attachment.getId(), content));
        }
    }

    /** The attachment and its bytes when {@code owner} owns it and the bytes are stored. */
    @Transactional(readOnly = true)
    public Optional<Download> load(User owner, long attachmentId) {
        return attachments.findOwned(attachmentId, owner.getId())
                .filter(Attachment::isStored)
                .flatMap(a -> contents.findById(a.getId())
                        .map(c -> new Download(a.getFilename(), a.getMimeType(), c.getContent())));
    }

    public record Download(String filename, String mimeType, byte[] content) {

        /**
         * The §5.25 response, used by the website and the API alike. Always
         * {@code attachment} so a stored HTML or SVG file can never render
         * on our origin.
         */
        public ResponseEntity<byte[]> toResponse() {
            return ResponseEntity.ok()
                    .contentType(mediaType())
                    .contentLength(content.length)
                    .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition(filename))
                    .header("X-Content-Type-Options", "nosniff")
                    .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                    .body(content);
        }

        // RFC 6266: an ASCII `filename` for old clients plus the exact UTF-8 name
        // in `filename*`. Spring's charset variant emits RFC 2047 words instead.
        static String contentDisposition(String filename) {
            String ascii = filename.replaceAll("[^\\x20-\\x7E]|[\"\\\\]", "_");
            String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8)
                    .replace("+", "%20").replace("*", "%2A");
            return ContentDisposition.attachment().filename(ascii).build() + "; filename*=UTF-8''" + encoded;
        }

        private MediaType mediaType() {
            if (mimeType == null) return MediaType.APPLICATION_OCTET_STREAM;
            try {
                MediaType type = MediaType.parseMediaType(mimeType);
                return type.isConcrete() ? type : MediaType.APPLICATION_OCTET_STREAM;
            } catch (InvalidMediaTypeException e) {
                return MediaType.APPLICATION_OCTET_STREAM;
            }
        }
    }
}

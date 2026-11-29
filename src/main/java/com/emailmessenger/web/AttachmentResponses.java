package com.emailmessenger.web;

import com.emailmessenger.service.AttachmentStorage;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * The download response for a stored attachment (docs/API.md §5.25), shared by
 * the website link and the API so both send the same headers. Always
 * {@code attachment} disposition, {@code nosniff} and a sandbox CSP: the bytes
 * come from arbitrary senders and are served from the app's own origin.
 */
public final class AttachmentResponses {

    private static final Pattern MIME = Pattern.compile(
            "[a-z0-9][a-z0-9!#$&^_.+-]{0,126}/[a-z0-9][a-z0-9!#$&^_.+-]{0,126}",
            Pattern.CASE_INSENSITIVE);

    private AttachmentResponses() {}

    public static ResponseEntity<byte[]> of(AttachmentStorage.Download.Found file) {
        return ResponseEntity.ok()
                .contentType(contentType(file.mimeType()))
                .contentLength(file.content().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(file.content());
    }

    static MediaType contentType(String mimeType) {
        if (mimeType == null || !MIME.matcher(mimeType).matches()) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        return MediaType.parseMediaType(mimeType);
    }
}

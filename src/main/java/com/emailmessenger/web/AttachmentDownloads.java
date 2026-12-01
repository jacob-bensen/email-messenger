package com.emailmessenger.web;

import com.emailmessenger.service.AttachmentStore;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.InvalidMimeTypeException;

import java.nio.charset.StandardCharsets;

/** The one response shape for attachment downloads, website and API alike. */
public final class AttachmentDownloads {

    private AttachmentDownloads() {}

    /**
     * Always {@code Content-Disposition: attachment} with {@code nosniff}: the
     * bytes come from arbitrary senders, and an HTML or SVG file rendered inline
     * on our origin would run script in the user's session.
     */
    public static ResponseEntity<byte[]> response(AttachmentStore.Download download) {
        return ResponseEntity.ok()
                .contentType(mediaType(download.mimeType()))
                .contentLength(download.content().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(download.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body(download.content());
    }

    private static MediaType mediaType(String mimeType) {
        if (mimeType == null || mimeType.isBlank()) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        try {
            MediaType type = MediaType.parseMediaType(mimeType);
            return type.isConcrete() ? type : MediaType.APPLICATION_OCTET_STREAM;
        } catch (InvalidMimeTypeException e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}

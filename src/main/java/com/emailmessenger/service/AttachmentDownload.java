package com.emailmessenger.service;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** A stored attachment ready to send to its owner. */
public record AttachmentDownload(String filename, String mimeType, byte[] content) {

    /**
     * The download response shared by the website and the API (docs/API.md
     * §5.25). Always {@code attachment} disposition, nosniff and a sandbox CSP,
     * because the bytes come from arbitrary senders and are served from our origin.
     */
    public ResponseEntity<byte[]> toResponse() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(mediaType());
        headers.setContentLength(content.length);
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(filename, StandardCharsets.UTF_8)
                .build());
        headers.setCacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate());
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Content-Security-Policy", "sandbox");
        return ResponseEntity.ok().headers(headers).body(content);
    }

    private MediaType mediaType() {
        if (mimeType == null || mimeType.isBlank()) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        try {
            MediaType type = MediaType.parseMediaType(mimeType);
            return type.isConcrete() ? type : MediaType.APPLICATION_OCTET_STREAM;
        } catch (InvalidMediaTypeException e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}

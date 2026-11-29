package com.emailmessenger.web;

import com.emailmessenger.service.AttachmentDownloadService.AttachmentDownload;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** The HTTP shape of an attachment download, shared by the website and the API (docs/API.md §5.25). */
public final class AttachmentResponses {

    private AttachmentResponses() {}

    public static ResponseEntity<byte[]> of(AttachmentDownload download) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.contentType()))
                .contentLength(download.content().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition(download))
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                // Even a mislabelled file opened in a tab cannot run script on our origin.
                .header("Content-Security-Policy", "sandbox")
                .body(download.content());
    }

    static String contentDisposition(AttachmentDownload download) {
        String name = download.filename();
        return (download.inline() ? "inline" : "attachment")
                + "; filename=\"" + asciiFallback(name) + "\""
                + "; filename*=UTF-8''" + rfc5987(name);
    }

    private static String asciiFallback(String name) {
        var out = new StringBuilder(name.length());
        for (char c : name.toCharArray()) {
            out.append(c >= 0x20 && c < 0x7f && c != '"' && c != '\\' ? c : '_');
        }
        return out.toString();
    }

    private static String rfc5987(String name) {
        var out = new StringBuilder();
        for (byte b : name.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || "!#$&+-.^_`|~".indexOf(c) >= 0) {
                out.append((char) c);
            } else {
                out.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16)))
                        .append(Character.toUpperCase(Character.forDigit(c & 0xf, 16)));
            }
        }
        return out.toString();
    }
}

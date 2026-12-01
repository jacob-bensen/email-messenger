package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.User;
import com.emailmessenger.service.AttachmentContentService;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.NoSuchElementException;

/** Downloads a bubble's 📎 attachment (API.md §5.25 is the API twin). */
@Controller
public class AttachmentController {

    private final UserService userService;
    private final AttachmentContentService attachments;

    AttachmentController(UserService userService, AttachmentContentService attachments) {
        this.userService = userService;
        this.attachments = attachments;
    }

    @GetMapping("/attachments/{id}")
    ResponseEntity<byte[]> download(@PathVariable Long id, Principal principal) {
        User owner = userService.requireByEmail(principal.getName());
        return attachments.download(owner, id)
                .map(AttachmentController::response)
                .orElseThrow(() -> new NoSuchElementException("No such attachment"));
    }

    /**
     * Always {@code attachment} disposition with {@code nosniff}: the bytes come
     * from arbitrary senders, so an HTML or SVG file must never render on our
     * origin.
     */
    public static ResponseEntity<byte[]> response(AttachmentContentService.Download download) {
        return ResponseEntity.ok()
                .contentType(mediaType(download.mimeType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(download.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noCache().cachePrivate())
                .contentLength(download.content().length)
                .body(download.content());
    }

    private static MediaType mediaType(String mimeType) {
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

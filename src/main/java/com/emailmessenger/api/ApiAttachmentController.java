package com.emailmessenger.api;

import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.service.AttachmentDownload;
import com.emailmessenger.service.AttachmentStore;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md §5.25 — the same {@link AttachmentStore} as the website's {@code /attachments/{id}}. */
@RestController
class ApiAttachmentController {

    private final UserRepository users;
    private final AttachmentStore attachmentStore;

    ApiAttachmentController(UserRepository users, AttachmentStore attachmentStore) {
        this.users = users;
        this.attachmentStore = attachmentStore;
    }

    @GetMapping("/api/v1/attachments/{id}")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal ApiPrincipal principal, @PathVariable long id) {
        var owner = users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Sign in again."));
        return attachmentStore.download(owner, id)
                .map(AttachmentDownload::toResponse)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "not_found", "No such attachment."));
    }
}

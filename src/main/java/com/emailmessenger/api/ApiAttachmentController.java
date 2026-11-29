package com.emailmessenger.api;

import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.service.AttachmentStore;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md §5.25, the same {@link AttachmentStore} lookup as the website's {@code /attachments/{id}}. */
@RestController
@RequestMapping("/api/v1")
class ApiAttachmentController {

    private final UserRepository users;
    private final AttachmentStore store;

    ApiAttachmentController(UserRepository users, AttachmentStore store) {
        this.users = users;
        this.store = store;
    }

    @GetMapping("/attachments/{id}")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal ApiPrincipal principal, @PathVariable long id) {
        var owner = users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Sign in again."));
        return store.load(owner, id)
                .map(AttachmentStore.Download::toResponse)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "not_found", "Attachment not found."));
    }
}

package com.emailmessenger.api;

import com.emailmessenger.domain.User;
import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.service.AttachmentStorage;
import com.emailmessenger.web.AttachmentResponses;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md §5.25: the same {@link AttachmentStorage} lookup as the website's download link. */
@RestController
@RequestMapping("/api/v1")
class ApiAttachmentController {

    private final UserRepository users;
    private final AttachmentStorage storage;

    ApiAttachmentController(UserRepository users, AttachmentStorage storage) {
        this.users = users;
        this.storage = storage;
    }

    @GetMapping("/attachments/{id}")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal ApiPrincipal principal, @PathVariable long id) {
        User owner = users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Sign in again."));
        return switch (storage.find(owner, id)) {
            case AttachmentStorage.Download.Found file -> AttachmentResponses.of(file);
            case AttachmentStorage.Download.NotStored ignored -> throw new ApiException(HttpStatus.NOT_FOUND,
                    "attachment_not_stored", "This attachment was not kept, so it cannot be downloaded.");
            case AttachmentStorage.Download.NotFound ignored -> throw new ApiException(HttpStatus.NOT_FOUND,
                    "not_found", "Attachment not found.");
        };
    }
}

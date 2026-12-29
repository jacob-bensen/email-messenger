package com.emailmessenger.api;

import com.emailmessenger.domain.User;
import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.service.AttachmentContentService;
import com.emailmessenger.web.AttachmentController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class ApiAttachmentController {

    private final UserRepository users;
    private final AttachmentContentService attachments;

    ApiAttachmentController(UserRepository users, AttachmentContentService attachments) {
        this.users = users;
        this.attachments = attachments;
    }

    @GetMapping("/attachments/{id}")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal ApiPrincipal principal, @PathVariable Long id) {
        User owner = users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Sign in again."));
        return attachments.download(owner, id)
                .map(AttachmentController::response)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "not_found",
                        "That attachment is not available for download."));
    }
}

package com.emailmessenger.api;

import com.emailmessenger.domain.User;
import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.service.AttachmentContentService;
import com.emailmessenger.service.AttachmentThumbnails;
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
    private final AttachmentThumbnails thumbnails;

    ApiAttachmentController(UserRepository users, AttachmentContentService attachments,
                            AttachmentThumbnails thumbnails) {
        this.users = users;
        this.attachments = attachments;
        this.thumbnails = thumbnails;
    }

    @GetMapping("/attachments/{id}/thumbnail")
    ResponseEntity<byte[]> thumbnail(@AuthenticationPrincipal ApiPrincipal principal, @PathVariable Long id) {
        return thumbnails.thumbnail(owner(principal), id)
                .map(AttachmentController::thumbnailResponse)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "not_found",
                        "No preview is available for that attachment."));
    }

    @GetMapping("/attachments/{id}")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal ApiPrincipal principal, @PathVariable Long id) {
        return attachments.download(owner(principal), id)
                .map(AttachmentController::response)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "not_found",
                        "That attachment is not available for download."));
    }

    private User owner(ApiPrincipal principal) {
        return users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Sign in again."));
    }
}

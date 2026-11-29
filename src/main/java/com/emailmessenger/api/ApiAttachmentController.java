package com.emailmessenger.api;

import com.emailmessenger.service.AttachmentDownloadService;
import com.emailmessenger.web.AttachmentResponses;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md §5.25. */
@RestController
class ApiAttachmentController {

    private final AttachmentDownloadService downloads;

    ApiAttachmentController(AttachmentDownloadService downloads) {
        this.downloads = downloads;
    }

    @GetMapping("/api/v1/attachments/{id}")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal ApiPrincipal principal, @PathVariable long id) {
        return downloads.find(principal.userId(), id)
                .map(AttachmentResponses::of)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "not_found", "No such attachment."));
    }
}

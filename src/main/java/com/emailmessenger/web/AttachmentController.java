package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.service.AttachmentDownloadService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.security.Principal;

/** The 📎 chip link on chat bubbles (docs/API.md §3 GET /attachments/{id}). */
@Controller
class AttachmentController {

    private final AttachmentDownloadService downloads;
    private final UserService userService;

    AttachmentController(AttachmentDownloadService downloads, UserService userService) {
        this.downloads = downloads;
        this.userService = userService;
    }

    @GetMapping("/attachments/{id}")
    ResponseEntity<byte[]> download(@PathVariable long id, Principal principal) {
        long ownerId = userService.requireByEmail(principal.getName()).getId();
        return downloads.find(ownerId, id)
                .map(AttachmentResponses::of)
                // NoSuchElementException renders the site's 404 page (GlobalExceptionHandler).
                .orElseThrow();
    }
}

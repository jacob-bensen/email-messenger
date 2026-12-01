package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.User;
import com.emailmessenger.service.AttachmentDownload;
import com.emailmessenger.service.AttachmentStore;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.security.Principal;

/** The 📎 chips' download link (docs/WEB.md); same {@link AttachmentStore} as the API's §5.25. */
@Controller
class AttachmentController {

    private final UserService userService;
    private final AttachmentStore attachmentStore;

    AttachmentController(UserService userService, AttachmentStore attachmentStore) {
        this.userService = userService;
        this.attachmentStore = attachmentStore;
    }

    @GetMapping("/attachments/{id}")
    ResponseEntity<byte[]> download(@PathVariable long id, Principal principal) {
        User owner = userService.requireByEmail(principal.getName());
        return attachmentStore.download(owner, id)
                .map(AttachmentDownload::toResponse)
                .orElseThrow();
    }
}

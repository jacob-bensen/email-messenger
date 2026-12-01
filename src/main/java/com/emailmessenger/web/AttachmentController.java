package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.User;
import com.emailmessenger.service.AttachmentStore;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.security.Principal;

/** Download link behind a bubble's 📎 chip (docs/WEB.md). */
@Controller
class AttachmentController {

    private final UserService userService;
    private final AttachmentStore attachmentStore;

    AttachmentController(UserService userService, AttachmentStore attachmentStore) {
        this.userService = userService;
        this.attachmentStore = attachmentStore;
    }

    @GetMapping("/chats/attachments/{id}")
    ResponseEntity<byte[]> download(@PathVariable long id, Principal principal) {
        User owner = userService.requireByEmail(principal.getName());
        return attachmentStore.download(owner, id)
                .map(AttachmentDownloads::response)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}

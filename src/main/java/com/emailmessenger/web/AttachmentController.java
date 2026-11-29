package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.service.AttachmentStore;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.security.Principal;
import java.util.NoSuchElementException;

/** The 📎 chip download on /chats (docs/WEB.md); the API twin is docs/API.md §5.25. */
@Controller
class AttachmentController {

    private final UserService userService;
    private final AttachmentStore store;

    AttachmentController(UserService userService, AttachmentStore store) {
        this.userService = userService;
        this.store = store;
    }

    @GetMapping("/attachments/{id}")
    ResponseEntity<byte[]> download(@PathVariable long id, Principal principal) {
        return store.load(userService.requireByEmail(principal.getName()), id)
                .map(AttachmentStore.Download::toResponse)
                .orElseThrow(() -> new NoSuchElementException("attachment " + id));
    }
}

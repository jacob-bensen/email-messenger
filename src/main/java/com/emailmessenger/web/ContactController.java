package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.service.ParticipantService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.security.Principal;

/** The "Rename" form in the chat page's member rail, sent by its script (docs/API.md §3). */
@Controller
class ContactController {

    private final ParticipantService contacts;
    private final UserService users;

    ContactController(ParticipantService contacts, UserService users) {
        this.contacts = contacts;
        this.users = users;
    }

    @PostMapping("/contacts/name")
    ResponseEntity<Void> rename(@RequestParam String email,
                                @RequestParam(required = false) String name,
                                Principal principal) {
        return switch (contacts.rename(users.requireByEmail(principal.getName()), email, name).outcome()) {
            case OK -> ResponseEntity.noContent().build();
            case TOO_LONG -> ResponseEntity.badRequest().build();
            case NOT_FOUND -> ResponseEntity.notFound().build();
        };
    }
}

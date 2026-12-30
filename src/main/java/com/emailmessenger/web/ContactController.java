package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.service.ConversationLabels;
import com.emailmessenger.service.ParticipantService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.security.Principal;
import java.util.List;

/** Contacts on the chat page and the To field's suggestions, called by script (docs/API.md §3). */
@Controller
class ContactController {

    private final ParticipantService contacts;
    private final UserService users;

    ContactController(ParticipantService contacts, UserService users) {
        this.contacts = contacts;
        this.users = users;
    }

    /** One person offered in the To field of a new message. */
    record Suggestion(String email, String name, String initials, int tone) {}

    @GetMapping("/contacts/suggest")
    @ResponseBody
    List<Suggestion> suggest(@RequestParam(name = "q", defaultValue = "") String query, Principal principal) {
        return contacts.suggest(users.requireByEmail(principal.getName()), query).stream()
                .map(p -> new Suggestion(p.getEmail(), p.getDisplayName(),
                        ConversationLabels.initials(p.getDisplayName(), p.getEmail()),
                        ConversationLabels.avatarTone(p.getEmail())))
                .toList();
    }

    /** "Always from Ada" under a message's hidden pictures, and its undo in the member rail. */
    @PostMapping("/contacts/pictures")
    ResponseEntity<Void> pictures(@RequestParam String email, @RequestParam boolean allowed, Principal principal) {
        return contacts.allowPictures(users.requireByEmail(principal.getName()), email, allowed)
                ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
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

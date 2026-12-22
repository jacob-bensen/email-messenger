package com.emailmessenger.api;

import com.emailmessenger.domain.User;
import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.service.ParticipantService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md §5.27; the rule is {@link ParticipantService#rename}, shared with the website's rail. */
@RestController
@RequestMapping("/api/v1/contacts")
class ApiContactController {

    private final UserRepository users;
    private final ParticipantService participants;

    ApiContactController(UserRepository users, ParticipantService participants) {
        this.users = users;
        this.participants = participants;
    }

    @PutMapping("/name")
    ApiDtos.ContactNameResponse rename(@AuthenticationPrincipal ApiPrincipal principal,
                                       @RequestBody ApiDtos.RenameContactRequest request) {
        if (request.email() == null || request.email().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "validation_failed", "email is required.");
        }
        User owner = users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Sign in again."));
        try {
            return ApiDtos.ContactNameResponse.of(participants.rename(owner, request.email(), request.name()));
        } catch (ParticipantService.UnknownContactException e) {
            throw new ApiException(HttpStatus.NOT_FOUND, "not_found", e.getMessage());
        } catch (ParticipantService.NameTooLongException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "validation_failed", e.getMessage());
        }
    }
}

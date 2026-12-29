package com.emailmessenger.api;

import com.emailmessenger.domain.User;
import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.service.ParticipantService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md §5.27, over the same {@link ParticipantService} as the website's member rail. */
@RestController
@RequestMapping("/api/v1/contacts")
class ApiContactController {

    private final ParticipantService contacts;
    private final UserRepository users;

    ApiContactController(ParticipantService contacts, UserRepository users) {
        this.contacts = contacts;
        this.users = users;
    }

    @PutMapping("/name")
    ApiDtos.ContactResponse rename(@AuthenticationPrincipal ApiPrincipal principal,
                                   @Valid @RequestBody ApiDtos.RenameContactRequest request) {
        User user = users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "unauthorized", "Sign in again."));
        ParticipantService.Rename result = contacts.rename(user, request.email(), request.displayName());
        return switch (result.outcome()) {
            case OK -> ApiDtos.ContactResponse.of(result.contact());
            case TOO_LONG -> throw new ApiException(HttpStatus.BAD_REQUEST, "validation_failed",
                    "Name must be " + ParticipantService.MAX_GIVEN_NAME + " characters or fewer.");
            case NOT_FOUND -> throw new ApiException(HttpStatus.NOT_FOUND, "not_found",
                    "Nobody with that address is in your mail.");
        };
    }
}

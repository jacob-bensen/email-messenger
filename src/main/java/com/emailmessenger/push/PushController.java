package com.emailmessenger.push;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.User;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.Map;

/** Called by {@code fragments/push-client} (docs/API.md §3). */
@RestController
class PushController {

    private final PushService push;
    private final PushServerKeys serverKeys;
    private final UserService users;

    PushController(PushService push, PushServerKeys serverKeys, UserService users) {
        this.push = push;
        this.serverKeys = serverKeys;
        this.users = users;
    }

    @GetMapping("/push/key")
    Map<String, String> key() {
        return Map.of("publicKey", serverKeys.get().publicKey());
    }

    @PostMapping("/push/subscribe")
    ResponseEntity<Void> subscribe(@RequestParam String endpoint, @RequestParam String p256dh,
                                   @RequestParam String auth, Principal principal) {
        return push.subscribe(user(principal), endpoint, p256dh, auth)
                .map(id -> ResponseEntity.noContent()
                        .header(HttpHeaders.SET_COOKIE, PushLogoutHandler.cookie(id).toString()).<Void>build())
                .orElseGet(() -> ResponseEntity.badRequest().build());
    }

    @PostMapping("/push/unsubscribe")
    ResponseEntity<Void> unsubscribe(@RequestParam String endpoint, Principal principal) {
        push.unsubscribe(user(principal), endpoint);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, PushLogoutHandler.noCookie().toString()).build();
    }

    @PostMapping("/push/test")
    ResponseEntity<Void> test(@RequestParam String endpoint, Principal principal) {
        return push.sendTest(user(principal), endpoint)
                ? ResponseEntity.noContent().build() : ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
    }

    private User user(Principal principal) {
        return users.requireByEmail(principal.getName());
    }
}

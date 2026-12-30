package com.emailmessenger.push;

import com.emailmessenger.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

import java.time.Duration;

/**
 * Signing out ends this browser's notifications: they show mail to whoever
 * looks at the screen. A cookie remembers which subscription is this browser's.
 */
@Component
public class PushLogoutHandler implements LogoutHandler {

    private static final String COOKIE = "conexus-push";

    private final PushService push;
    private final UserRepository users;

    PushLogoutHandler(PushService push, UserRepository users) {
        this.push = push;
        this.users = users;
    }

    @Override
    public void logout(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        var cookie = WebUtils.getCookie(request, COOKIE);
        if (cookie == null) {
            return;
        }
        if (authentication != null && cookie.getValue().matches("\\d{1,18}")) {
            users.findByEmail(authentication.getName())
                    .ifPresent(user -> push.unsubscribe(user, Long.parseLong(cookie.getValue())));
        }
        response.addHeader(HttpHeaders.SET_COOKIE, noCookie().toString());
    }

    static ResponseCookie cookie(long subscriptionId) {
        return builder(String.valueOf(subscriptionId)).maxAge(Duration.ofDays(400)).build();
    }

    static ResponseCookie noCookie() {
        return builder("").maxAge(0).build();
    }

    private static ResponseCookie.ResponseCookieBuilder builder(String value) {
        return ResponseCookie.from(COOKIE, value).path("/").httpOnly(true).sameSite("Lax");
    }
}

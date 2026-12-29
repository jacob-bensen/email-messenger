package com.emailmessenger.web;

import com.emailmessenger.auth.AppearanceSettings;
import com.emailmessenger.auth.UserService;
import com.emailmessenger.billing.BillingService;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.MailAccountService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.security.Principal;

/**
 * Supplies the left sidebar's data (connected mailboxes, profile name, billing
 * availability, and which section is active) to every authenticated page, so the
 * persistent nav renders identically across the inbox, sender chat, mailboxes,
 * and account views without each controller repeating the wiring.
 */
@ControllerAdvice
class NavModelAdvice {

    private final UserService userService;
    private final MailAccountService mailAccountService;
    private final BillingService billingService;

    NavModelAdvice(UserService userService,
                   MailAccountService mailAccountService,
                   BillingService billingService) {
        this.userService = userService;
        this.mailAccountService = mailAccountService;
        this.billingService = billingService;
    }

    @ModelAttribute
    void populateNav(Principal principal, HttpServletRequest request, Model model) {
        model.addAttribute("navActive", activeSection(request.getRequestURI()));
        applyAppearance(request, model);
        if (principal == null) {
            return;
        }
        User user = userService.findByEmail(principal.getName()).orElse(null);
        if (user == null) {
            return;
        }
        String name = (user.getDisplayName() != null && !user.getDisplayName().isBlank())
                ? user.getDisplayName() : user.getEmail();
        model.addAttribute("navProfileName", name);
        model.addAttribute("navMailboxes", mailAccountService.list(user).stream()
                .map(a -> new NavMailbox(a.getId(), a.getUsername(), a.isPollingSuspended()))
                .toList());
        model.addAttribute("navHasBilling", billingService.hasManagedBilling(user));
    }

    /**
     * Resolves the saved appearance cookies into {@code <html>} attributes the
     * templates set ({@code data-theme}/{@code data-accent}). "System" theme and
     * the default green accent are left unset so the OS media query / default
     * palette apply. See {@link com.emailmessenger.auth.AppearanceSettings}.
     */
    private static void applyAppearance(HttpServletRequest request, Model model) {
        model.addAttribute("htmlTheme",
                AppearanceSettings.themeAttribute(cookie(request, AppearanceSettings.THEME_COOKIE)));
        model.addAttribute("htmlAccent",
                AppearanceSettings.accentAttribute(cookie(request, AppearanceSettings.ACCENT_COOKIE)));
    }

    private static String cookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) {
            return null;
        }
        for (jakarta.servlet.http.Cookie c : request.getCookies()) {
            if (name.equals(c.getName())) {
                return c.getValue();
            }
        }
        return null;
    }

    private static String activeSection(String uri) {
        if (uri == null) {
            return "";
        }
        if (uri.equals("/chats") || uri.startsWith("/chats/")) {
            return "chats";
        }
        if (uri.equals("/threads") || uri.startsWith("/threads/") || uri.startsWith("/senders")) {
            return "inbox";
        }
        // Mailbox management and account settings both live under the Settings
        // section now, so the single Settings nav item highlights for either.
        if (uri.startsWith("/mailboxes") || uri.startsWith("/account")) {
            return "settings";
        }
        if (uri.startsWith("/pricing")) {
            return "pricing";
        }
        return "";
    }

    /** {@code stopped}: polling gave up after repeated failures, so no new mail arrives. */
    record NavMailbox(Long id, String address, boolean stopped) {}
}

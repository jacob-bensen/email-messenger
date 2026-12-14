package com.emailmessenger.auth;

import com.emailmessenger.domain.AuthEvent;
import com.emailmessenger.domain.User;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.util.List;

/**
 * Authenticated self-serve account page.
 *
 * <p>{@code GET /account} shows current email/display name + the change
 * forms. {@code POST /account/password} swaps the bcrypt hash and
 * flashes a status outcome. {@code POST /account/email} swaps the
 * username on the {@code users} row, ends the current session, and
 * redirects to {@code /login?email-changed} so the user signs back in
 * as the new address (and a verification mail is already on the way).
 */
@Controller
class AccountController {

    static final int RECENT_ACTIVITY_LIMIT = 10;

    private final AccountService accountService;
    private final UserService userService;
    private final AuthEventService authEventService;
    private final SignedInDeviceService devices;
    private final PasswordResetService passwordResetService;

    AccountController(AccountService accountService,
                      UserService userService,
                      AuthEventService authEventService,
                      SignedInDeviceService devices,
                      PasswordResetService passwordResetService) {
        this.passwordResetService = passwordResetService;
        this.accountService = accountService;
        this.userService = userService;
        this.authEventService = authEventService;
        this.devices = devices;
    }

    @GetMapping("/account")
    String account(Principal principal, Model model) {
        User user = userService.requireByEmail(principal.getName());
        model.addAttribute("currentEmail", user.getEmail());
        model.addAttribute("displayName", user.getDisplayName());
        model.addAttribute("emailVerified", user.isEmailVerified());
        model.addAttribute("passwordSet", user.isPasswordSet());
        model.addAttribute("billing", accountService.billingSummary(user));
        model.addAttribute("devices", devices.list(user.getId(), null));
        List<AuthEvent> recentActivity = authEventService.recentFor(user, RECENT_ACTIVITY_LIMIT);
        model.addAttribute("recentActivity", recentActivity);
        return "account";
    }

    // Settings subsections whose controls aren't built yet — each template
    // presents its options as "coming soon". Privacy & data also covers the
    // compliance tools (data export, account deletion, consent).
    @GetMapping("/account/notifications")
    String notifications() {
        return "account-notifications";
    }

    @GetMapping("/account/appearance")
    String appearance(HttpServletRequest request, Model model) {
        model.addAttribute("currentTheme",
                AppearanceSettings.theme(readCookie(request, AppearanceSettings.THEME_COOKIE)));
        model.addAttribute("currentAccent",
                AppearanceSettings.accent(readCookie(request, AppearanceSettings.ACCENT_COOKIE)));
        return "account-appearance";
    }

    @PostMapping("/account/appearance")
    String saveAppearance(@RequestParam(value = "theme", required = false) String theme,
                          @RequestParam(value = "accent", required = false) String accent,
                          HttpServletResponse response,
                          RedirectAttributes redirectAttributes) {
        writeCookie(response, AppearanceSettings.THEME_COOKIE, AppearanceSettings.theme(theme));
        writeCookie(response, AppearanceSettings.ACCENT_COOKIE, AppearanceSettings.accent(accent));
        redirectAttributes.addFlashAttribute("appearanceSaved", true);
        return "redirect:/account/appearance";
    }

    private static String readCookie(HttpServletRequest request, String name) {
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (name.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    private static void writeCookie(HttpServletResponse response, String name, String value) {
        Cookie cookie = new Cookie(name, value);
        cookie.setPath("/");
        cookie.setMaxAge(60 * 60 * 24 * 365);
        response.addCookie(cookie);
    }

    @GetMapping("/account/privacy")
    String privacy() {
        return "account-privacy";
    }

    @PostMapping("/account/devices/{id}/revoke")
    String revokeDevice(@PathVariable long id, Principal principal, RedirectAttributes redirectAttributes) {
        User user = userService.requireByEmail(principal.getName());
        boolean revoked = devices.revoke(user.getId(), id);
        redirectAttributes.addFlashAttribute("devicesOutcome", revoked ? "REVOKED" : "NOT_FOUND");
        return "redirect:/account#devices";
    }

    @PostMapping("/account/devices/revoke-all")
    String revokeAllDevices(Principal principal, RedirectAttributes redirectAttributes) {
        User user = userService.requireByEmail(principal.getName());
        devices.revokeAllExcept(user.getId(), null);
        redirectAttributes.addFlashAttribute("devicesOutcome", "REVOKED_ALL");
        return "redirect:/account#devices";
    }

    // A Google-only account's first password goes through the emailed reset
    // link, which proves the address the same way for website and mobile.
    @PostMapping("/account/password/setup")
    String setUpPassword(Principal principal, RedirectAttributes redirectAttributes) {
        User user = userService.requireByEmail(principal.getName());
        if (!user.isPasswordSet()) {
            passwordResetService.requestReset(user.getEmail());
            redirectAttributes.addFlashAttribute("passwordSetupSent", true);
        }
        return "redirect:/account";
    }

    @PostMapping("/account/password")
    String changePassword(@RequestParam(value = "currentPassword", required = false) String currentPassword,
                          @RequestParam(value = "newPassword", required = false) String newPassword,
                          Principal principal,
                          RedirectAttributes redirectAttributes) {
        User user = userService.requireByEmail(principal.getName());
        AccountService.PasswordChange change =
                accountService.changePassword(user, currentPassword, newPassword, null);
        redirectAttributes.addFlashAttribute("passwordOutcome", change.outcome().name());
        redirectAttributes.addFlashAttribute("passwordRevokedDevices", change.revokedDevices());
        return "redirect:/account";
    }

    @PostMapping("/account/display-name")
    String changeDisplayName(@RequestParam(value = "displayName", required = false) String displayName,
                             Principal principal,
                             RedirectAttributes redirectAttributes) {
        User user = userService.requireByEmail(principal.getName());
        AccountService.DisplayNameOutcome outcome = accountService.changeDisplayName(user, displayName);
        redirectAttributes.addFlashAttribute("displayNameOutcome", outcome.name());
        return "redirect:/account";
    }

    @PostMapping("/account/email")
    String changeEmail(@RequestParam(value = "currentPassword", required = false) String currentPassword,
                       @RequestParam(value = "newEmail", required = false) String newEmail,
                       Principal principal,
                       HttpServletRequest request,
                       RedirectAttributes redirectAttributes) {
        User user = userService.requireByEmail(principal.getName());
        AccountService.EmailChangeOutcome outcome =
                accountService.changeEmail(user, currentPassword, newEmail);
        if (outcome == AccountService.EmailChangeOutcome.OK) {
            // Session principal still points at the old username; let the
            // user re-authenticate as the new address.
            SecurityContextHolder.clearContext();
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            return "redirect:/login?email-changed";
        }
        redirectAttributes.addFlashAttribute("emailOutcome", outcome.name());
        return "redirect:/account";
    }
}

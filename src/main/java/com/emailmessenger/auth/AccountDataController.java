package com.emailmessenger.auth;

import com.emailmessenger.domain.User;
import com.emailmessenger.repository.TeamMemberRepository;
import com.emailmessenger.repository.TeamRepository;
import com.emailmessenger.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;

/** Settings → Data &amp; privacy: pictures, a copy of everything, and the end of the account. */
@Controller
class AccountDataController {

    private final UserService users;
    private final UserRepository userRepository;
    private final TeamRepository teams;
    private final TeamMemberRepository teamMembers;
    private final AccountExportService exports;
    private final AccountDeletionService deletions;
    private final Clock clock;

    AccountDataController(UserService users, UserRepository userRepository, TeamRepository teams,
                          TeamMemberRepository teamMembers, AccountExportService exports,
                          AccountDeletionService deletions, Clock clock) {
        this.users = users;
        this.userRepository = userRepository;
        this.teams = teams;
        this.teamMembers = teamMembers;
        this.exports = exports;
        this.deletions = deletions;
        this.clock = clock;
    }

    @GetMapping("/account/privacy")
    String privacy(Principal principal, Model model) {
        User user = users.requireByEmail(principal.getName());
        model.addAttribute("currentEmail", user.getEmail());
        model.addAttribute("passwordSet", user.isPasswordSet());
        model.addAttribute("loadPictures", user.isLoadPictures());
        // Everybody who opened the team page owns a team; it only matters with others in it.
        model.addAttribute("ownsSharedTeam", teams.findByOwnerUser(user)
                .filter(team -> teamMembers.findByTeamOrderByJoinedAtAsc(team).size() > 1).isPresent());
        return "account-privacy";
    }

    @PostMapping("/account/pictures")
    String pictures(@RequestParam(defaultValue = "false") boolean loadPictures, Principal principal,
                    RedirectAttributes redirectAttributes) {
        User user = users.requireByEmail(principal.getName());
        user.setLoadPictures(loadPictures);
        userRepository.save(user);
        redirectAttributes.addFlashAttribute("picturesSaved", true);
        return "redirect:/account/privacy";
    }

    /** Written on this thread: an async response would be cut off after the server's 30 s limit. */
    @GetMapping("/account/export")
    void export(Principal principal, HttpServletResponse response) throws IOException {
        User user = users.requireByEmail(principal.getName());
        response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename("conexusmail-" + LocalDate.now(clock) + ".zip").build().toString());
        exports.write(user, response.getOutputStream());
    }

    @PostMapping("/account/delete")
    String delete(@RequestParam(required = false) String confirmation, Principal principal,
                  HttpServletRequest request, RedirectAttributes redirectAttributes) {
        AccountDeletionService.Outcome outcome =
                deletions.delete(users.requireByEmail(principal.getName()), confirmation);
        if (outcome != AccountDeletionService.Outcome.OK) {
            redirectAttributes.addFlashAttribute("deleteOutcome", outcome.name());
            return "redirect:/account/privacy#delete";
        }
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return "redirect:/login?account-deleted";
    }
}

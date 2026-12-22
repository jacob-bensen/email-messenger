package com.emailmessenger.api;

import com.emailmessenger.auth.AccountService;
import com.emailmessenger.auth.AuthEventService;
import com.emailmessenger.auth.LoginThrottleService;
import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.AuthEvent;
import com.emailmessenger.domain.AuthEventType;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.AuthEventRepository;
import com.emailmessenger.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * docs/API.md §2 (current-password lock) and the §5.21 notice to the previous
 * address. Deliberately not {@code @Transactional}: whether a refused attempt
 * is still counted, and the notice sent, depend on real commits.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApiPasswordCheckLockTest {

    private static final String EMAIL = "lock-ada@example.com";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired UserRepository users;
    @Autowired AccountService accounts;
    @Autowired AuthEventService authEvents;
    @Autowired AuthEventRepository events;
    @Autowired LoginThrottleService throttle;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;

    @MockitoBean JavaMailSender mailSender;

    private User owner;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage((Session) null));
        owner = userService.register(EMAIL, "correct-horse", "Ada Lovelace");
        token = objectMapper.readTree(login(EMAIL).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("token").asText();
        clearInvocations(mailSender);
    }

    @AfterEach
    void deleteCommittedRows() {
        for (String table : List.of("auth_events", "api_tokens", "email_verifications", "password_reset_tokens")) {
            jdbc.update("DELETE FROM " + table + " WHERE user_id = ?", owner.getId());
        }
        jdbc.update("DELETE FROM users WHERE id = ?", owner.getId());
    }

    @Test
    void wrongPasswordsOnBothChangesAndBothClientsLockTogether() throws Exception {
        changePassword("wrong").andExpect(status().isUnprocessableEntity());
        changePassword("wrong").andExpect(status().isUnprocessableEntity());
        changeEmail("wrong", "new-ada@example.com").andExpect(status().isUnprocessableEntity());
        for (int i = 3; i < throttle.getMaxFailures(); i++) {
            webPasswordChange("wrong").andExpect(flash().attribute("passwordOutcome", "CURRENT_INCORRECT"));
        }

        changePassword("correct-horse")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("too_many_attempts"));
        changeEmail("correct-horse", "new-ada@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("too_many_attempts"));
        webPasswordChange("correct-horse").andExpect(flash().attribute("passwordOutcome", "TOO_MANY_ATTEMPTS"));

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(EMAIL));
        login(EMAIL).andExpect(status().isOk());
        mockMvc.perform(get("/account").with(user(EMAIL)))
                .andExpect(content().string(containsString("Wrong current password entered")));
        mockMvc.perform(get("/account").with(user(EMAIL)).flashAttr("passwordOutcome", "TOO_MANY_ATTEMPTS"))
                .andExpect(content().string(containsString("Too many wrong passwords.")));
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void failuresOutsideTheWindowAndFailedSignInsDoNotCount() throws Exception {
        LocalDateTime now = LocalDateTime.now(clock);
        for (int i = 0; i < throttle.getMaxFailures(); i++) {
            AuthEvent old = new AuthEvent(owner, EMAIL, AuthEventType.PASSWORD_CHECK_FAILED, null);
            old.setCreatedAt(now.minus(throttle.getWindow()).minusMinutes(1));
            events.save(old);
            authEvents.record(owner, EMAIL, AuthEventType.LOGIN_FAILURE, null);
        }

        changePassword("correct-horse").andExpect(status().isOk());
    }

    @Test
    void parallelGuessesCannotOutrunTheLock() throws Exception {
        int max = throttle.getMaxFailures();
        List<Callable<AccountService.PasswordChangeOutcome>> guesses = new ArrayList<>();
        for (int i = 0; i < max + 5; i++) {
            guesses.add(() -> accounts.changePassword(owner, "wrong", "battery-staple", null).outcome());
        }
        List<AccountService.PasswordChangeOutcome> outcomes = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            for (Future<AccountService.PasswordChangeOutcome> f : pool.invokeAll(guesses)) {
                outcomes.add(f.get());
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(outcomes).filteredOn(o -> o == AccountService.PasswordChangeOutcome.CURRENT_INCORRECT)
                .hasSize(max);
        assertThat(outcomes).filteredOn(o -> o == AccountService.PasswordChangeOutcome.TOO_MANY_ATTEMPTS)
                .hasSize(5);
    }

    @Test
    void anEmailChangeIsAnnouncedToThePreviousAddress() throws Exception {
        changeEmail("correct-horse", "new-ada@example.com").andExpect(status().isOk());

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, times(2)).send(sent.capture());
        assertThat(sent.getAllValues().get(0).getAllRecipients()[0]).hasToString("new-ada@example.com");
        MimeMessage notice = sent.getAllValues().get(1);
        assertThat(notice.getAllRecipients()).hasSize(1);
        assertThat(notice.getAllRecipients()[0]).hasToString(EMAIL);
        assertThat(notice.getSubject()).isEqualTo("Your ConexusMail email address was changed");
        assertThat(notice.getContent().toString()).contains("Hi Ada Lovelace", EMAIL)
                .doesNotContain("new-ada@example.com");
    }

    @Test
    void aNoticeThatCannotBeSentDoesNotFailTheChange() throws Exception {
        doThrow(new MailSendException("relay down")).when(mailSender).send(any(MimeMessage.class));

        changeEmail("correct-horse", "new-ada@example.com").andExpect(status().isOk());

        assertThat(users.findById(owner.getId()).orElseThrow().getEmail()).isEqualTo("new-ada@example.com");
    }

    private ResultActions login(String email) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        new ApiDtos.LoginRequest(email, "correct-horse", "Pixel 9"))));
    }

    private ResultActions changePassword(String current) throws Exception {
        return send("/api/v1/account/password", new ApiDtos.ChangePasswordRequest(current, "battery-staple"));
    }

    private ResultActions changeEmail(String current, String newEmail) throws Exception {
        return send("/api/v1/account/email", new ApiDtos.ChangeEmailRequest(current, newEmail));
    }

    private ResultActions send(String path, Object body) throws Exception {
        return mockMvc.perform(post(path).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions webPasswordChange(String current) throws Exception {
        return mockMvc.perform(post("/account/password").with(user(EMAIL)).with(csrf())
                .param("currentPassword", current).param("newPassword", "battery-staple"));
    }
}

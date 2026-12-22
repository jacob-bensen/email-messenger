package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.AuthEventType;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.ApiTokenRepository;
import com.emailmessenger.repository.AuthEventRepository;
import com.emailmessenger.repository.EmailVerificationTokenRepository;
import com.emailmessenger.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Message;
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
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * docs/API.md §2, §5.20–5.21. Deliberately not {@code @Transactional}: a refused request rolls its
 * own transaction back, and an outer test transaction would hide a failure row lost that way.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApiPasswordGuessingTest {

    // Its own address, so the IP throttle never sees other tests' failures or passes ours on.
    private static final String IP = "203.0.113.77";
    private static final String EMAIL = "guess@example.com";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired UserRepository users;
    @Autowired ApiTokenRepository apiTokens;
    @Autowired AuthEventRepository authEvents;
    @Autowired EmailVerificationTokenRepository verificationTokens;
    @MockitoBean JavaMailSender mailSender;

    private User user;

    @BeforeEach
    void setUp() {
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage((Session) null));
        user = userService.register(EMAIL, "correct-horse", "Ada");
    }

    @AfterEach
    void cleanUp() {
        authEvents.deleteAll(authEvents.findAll().stream().filter(e -> IP.equals(e.getIpAddress())).toList());
        apiTokens.deleteAll(apiTokens.findAll().stream()
                .filter(t -> t.getUser().getId().equals(user.getId())).toList());
        verificationTokens.deleteAll(verificationTokens.findAll().stream()
                .filter(t -> t.getUser().getId().equals(user.getId())).toList());
        users.deleteById(user.getId());
    }

    @Test
    void failedSignInsAreKeptAndLockTheAccount() throws Exception {
        for (int i = 0; i < 5; i++) {
            signIn("nope").andExpect(status().isUnauthorized());
        }

        assertThat(count(AuthEventType.LOGIN_FAILURE)).isEqualTo(5);
        signIn("correct-horse")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("too_many_attempts"));
    }

    @Test
    void anUnknownEmailIsRecordedAndStillA401() throws Exception {
        send("/api/v1/auth/login", null, Map.of("email", "nobody@example.com", "password", "nope",
                "deviceName", "Pixel 9"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("invalid_credentials"));

        assertThat(count(AuthEventType.LOGIN_FAILURE)).isEqualTo(1);
    }

    @Test
    void wrongCurrentPasswordsLockBothFormsButNotSignIn() throws Exception {
        String token = token();
        for (int i = 0; i < 3; i++) {
            changePassword(token, "nope", "battery-staple")
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("current_password_incorrect"));
        }
        // Not a guess: refused before the current password is looked at.
        changePassword(token, "nope", "short").andExpect(jsonPath("$.error.code").value("password_too_short"));
        for (int i = 0; i < 2; i++) {
            changeEmail(token, "nope", "moved@example.com")
                    .andExpect(jsonPath("$.error.code").value("current_password_incorrect"));
        }

        assertThat(count(AuthEventType.CURRENT_PASSWORD_FAILURE)).isEqualTo(5);
        changePassword(token, "correct-horse", "battery-staple")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("too_many_attempts"));
        changeEmail(token, "correct-horse", "moved@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("too_many_attempts"));
        assertThat(users.findById(user.getId()).orElseThrow().getEmail()).isEqualTo(EMAIL);
        signIn("correct-horse").andExpect(status().isOk());
    }

    @Test
    void failedSignInsDoNotLockTheSignedInUserOut() throws Exception {
        String token = token();
        for (int i = 0; i < 5; i++) {
            signIn("nope");
        }

        changePassword(token, "correct-horse", "battery-staple").andExpect(status().isOk());
    }

    @Test
    void anEmailChangeTellsTheOldAddressWithoutNamingTheNewOne() throws Exception {
        changeEmail(token(), "correct-horse", "moved@example.com").andExpect(status().isOk());

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, atLeastOnce()).send(sent.capture());
        List<MimeMessage> toOld = sent.getAllValues().stream().filter(m -> to(m).equals(EMAIL)).toList();
        assertThat(toOld).hasSize(1);
        assertThat(toOld.get(0).getSubject()).isEqualTo("Your ConexusMail sign-in email was changed");
        assertThat(toOld.get(0).getContent().toString()).contains(EMAIL).doesNotContain("moved@example.com");
    }

    @Test
    void aRefusedEmailChangeSendsNoNotice() throws Exception {
        changeEmail(token(), "correct-horse", "not-an-address").andExpect(status().isUnprocessableEntity());

        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void aFailingNoticeDoesNotFailTheChange() throws Exception {
        doThrow(new MailSendException("relay down")).when(mailSender).send(any(MimeMessage.class));

        changeEmail(token(), "correct-horse", "moved@example.com")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("moved@example.com"));
        assertThat(users.findById(user.getId()).orElseThrow().getEmail()).isEqualTo("moved@example.com");
    }

    private static String to(MimeMessage message) {
        try {
            return message.getRecipients(Message.RecipientType.TO)[0].toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String token() throws Exception {
        return objectMapper.readTree(signIn("correct-horse").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("token").asText();
    }

    private ResultActions changePassword(String token, String current, String next) throws Exception {
        return send("/api/v1/account/password", token, Map.of("currentPassword", current, "newPassword", next));
    }

    private ResultActions changeEmail(String token, String current, String email) throws Exception {
        return send("/api/v1/account/email", token, Map.of("currentPassword", current, "newEmail", email));
    }

    private ResultActions signIn(String password) throws Exception {
        return send("/api/v1/auth/login", null,
                Map.of("email", EMAIL, "password", password, "deviceName", "Pixel 9"));
    }

    private ResultActions send(String path, String token, Map<String, String> body) throws Exception {
        var request = post(path).header("X-Forwarded-For", IP)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return mockMvc.perform(request);
    }

    private long count(AuthEventType type) {
        return authEvents.findAll().stream()
                .filter(e -> e.getEventType() == type && IP.equals(e.getIpAddress())).count();
    }
}

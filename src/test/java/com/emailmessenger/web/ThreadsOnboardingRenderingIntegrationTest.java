package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.billing.TrialConversionNudgeService;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.MailAccount;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MailAccountRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.service.ReplyService;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Boots the real Thymeleaf stack and renders the empty-inbox onboarding
 * card — the first thing every new user sees. Expression errors inside
 * that card are only raised when the branch actually renders (Thymeleaf
 * parses attribute expressions lazily), so without these tests a broken
 * onboarding expression ships as a 500 on /threads for every fresh
 * signup while the whole suite stays green. That is precisely what
 * happened with a bad quote escape in the onboarding subtitle.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ThreadsOnboardingRenderingIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired MailAccountRepository mailAccountRepository;
    @Autowired EmailThreadRepository threadRepository;
    @Autowired MessageRepository messageRepository;
    @Autowired ParticipantRepository participantRepository;

    @MockBean ReplyService replyService;
    @MockBean TrialConversionNudgeService trialConversionNudgeService;

    private User user;

    @BeforeEach
    void setUp() {
        user = userService.register("onboarding-render@example.com", "password1", "Newbie");
        when(trialConversionNudgeService.nudgeFor(any(User.class))).thenReturn(Optional.empty());
    }

    @Test
    @WithMockUser(username = "onboarding-render@example.com")
    void emptyInboxWithoutMailboxRendersWelcomeChecklist() throws Exception {
        String body = mockMvc.perform(get("/threads"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("class=\"onboarding-card\"");
        assertThat(body).contains("Welcome to MailIM");
        assertThat(body).contains("A few quick steps and your email becomes a chat.");
        assertThat(body).contains("Connect your inbox");
    }

    @Test
    @WithMockUser(username = "onboarding-render@example.com")
    void emptyInboxWithMailboxConnectedRendersImportingState() throws Exception {
        mailAccountRepository.save(new MailAccount(user, "imap.example.com", 993, true,
                "newbie@example.com", "cipher"));

        String body = mockMvc.perform(get("/threads"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("class=\"onboarding-card\"");
        assertThat(body).contains("Your inbox is connected");
        assertThat(body).contains("importing your conversations");
    }

    /**
     * The authenticated conversation view must render through the real
     * template engine. conversation.html negates {@code demoMode} in SpEL
     * ("!demoMode and ..."), which throws if the controller leaves the
     * attribute unset — the /demo page (which sets it) kept working while
     * every real conversation open returned a 500.
     */
    @Test
    @WithMockUser(username = "onboarding-render@example.com")
    void ownConversationRendersWithReplyFormAndNoDemoChrome() throws Exception {
        Participant sender = participantRepository.save(
                new Participant("ava-conv@example.com", "Ava Conv"));
        EmailThread thread = threadRepository.save(
                new EmailThread(user, "Render check thread", "<conv-render@x>"));
        Message message = messageRepository.save(new Message(thread, sender, "Render check thread",
                "Hello from the rendering test.", null, LocalDateTime.now(ZoneOffset.UTC)));
        thread.addMessage(message); // keep the in-memory collection in sync, as the import service does

        String body = mockMvc.perform(get("/threads/" + thread.getId()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("Render check thread");
        assertThat(body).contains("Hello from the rendering test.");
        assertThat(body).contains("class=\"reply-area\"");
        assertThat(body).doesNotContain("demo-banner");
    }
}

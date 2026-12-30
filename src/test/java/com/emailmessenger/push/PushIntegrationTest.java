package com.emailmessenger.push;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.EmailImportService;
import com.emailmessenger.email.NewMailEvent;
import com.emailmessenger.repository.PushSubscriptionRepository;
import com.emailmessenger.service.ConversationFiling;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.net.http.HttpRequest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasLength;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@WithMockUser(username = "push@example.com")
class PushIntegrationTest {

    private static final String ENDPOINT = "https://fcm.googleapis.com/fcm/send/abc";
    private static final String KEY =
            "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";
    private static final String AUTH = "BTBZMqHH6r4Tts7J_aSIgg";

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired PushSubscriptionRepository subscriptions;
    @Autowired PushService push;
    @Autowired NewMailPush newMailPush;
    @Autowired EmailImportService imports;
    @Autowired ConversationFiling filing;
    @MockitoSpyBean PushSender sender;

    private User owner;
    private int mails;

    @BeforeEach
    void setUp() {
        owner = userService.register("push@example.com", "password1", "Owner");
    }

    @Test
    void theServerKeyStaysTheSame() throws Exception {
        String first = mockMvc.perform(get("/push/key")).andExpect(jsonPath("$.publicKey", hasLength(87)))
                .andReturn().getResponse().getContentAsString();
        assertThat(mockMvc.perform(get("/push/key")).andReturn().getResponse().getContentAsString()).isEqualTo(first);
    }

    @Test
    void subscribingTwiceKeepsOneAndUnsubscribingRemovesIt() throws Exception {
        subscribe(ENDPOINT, 204);
        subscribe(ENDPOINT, 204);
        assertThat(subscriptions.findByUserId(owner.getId())).hasSize(1);

        mockMvc.perform(post("/push/unsubscribe").with(csrf()).param("endpoint", ENDPOINT))
                .andExpect(status().isNoContent());
        assertThat(subscriptions.findByUserId(owner.getId())).isEmpty();
    }

    @Test
    void onlyTheBrowsersPushServicesAreEverCalled() throws Exception {
        for (String endpoint : List.of("http://fcm.googleapis.com/x", "https://127.0.0.1/x", "https://example.com/x",
                "https://fcm.googleapis.com:8443/x", "https://fcm.googleapis.com.evil.example/x",
                "https://evil@fcm.googleapis.com/x", "https://evilpush.apple.com/x", "not a url")) {
            subscribe(endpoint, 400);
        }
        subscribe("https://web.push.apple.com/abc", 204);
        subscribe("https://updates.push.services.mozilla.com/wpush/v2/abc", 204);
    }

    @Test
    void signingOutEndsThisBrowsersNotificationsOnly() throws Exception {
        subscribe(ENDPOINT, 204);
        subscribe(ENDPOINT + "-other", 204);
        String id = String.valueOf(subscriptions.findByEndpoint(ENDPOINT).orElseThrow().getId());

        mockMvc.perform(post("/logout").with(csrf()).cookie(new Cookie("conexus-push", id)));

        assertThat(subscriptions.findByUserId(owner.getId())).extracting(s -> s.getEndpoint())
                .containsExactly(ENDPOINT + "-other");
    }

    @Test
    void aTestIsSentAndAGoneBrowserIsForgotten() throws Exception {
        subscribe(ENDPOINT, 204);
        doReturn(201).when(sender).post(any());
        mockMvc.perform(post("/push/test").with(csrf()).param("endpoint", ENDPOINT)).andExpect(status().isNoContent());
        ArgumentCaptor<HttpRequest> request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(sender).post(request.capture());
        assertThat(request.getValue().headers().firstValue("Content-Encoding")).contains("aes128gcm");
        assertThat(request.getValue().headers().firstValue("Authorization").orElseThrow()).startsWith("vapid t=");

        doReturn(410).when(sender).post(any());
        mockMvc.perform(post("/push/test").with(csrf()).param("endpoint", ENDPOINT))
                .andExpect(status().isBadGateway());
        assertThat(subscriptions.findByUserId(owner.getId())).isEmpty();
    }

    @Test
    void oneNotePerChatWithItsNewestMessage() throws Exception {
        List<Long> ids = List.of(
                mail("Ada <ada@acme.com>", "First", 3).getId(),
                mail("Ada <ada@acme.com>", "Second", 2).getId(),
                mail("bob@acme.com", "Hello", 1).getId());

        assertThat(newMailPush.notesFor(ids)).extracting(PushNote::title, PushNote::body)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("bob@acme.com", "Hello"),
                        org.assertj.core.groups.Tuple.tuple("Ada", "Second"));
        assertThat(newMailPush.notesFor(ids)).allSatisfy(n -> assertThat(n.url()).isEqualTo("/chats/" + n.tag()));
    }

    @Test
    void mutedChatsAndOldMailStaySilent() throws Exception {
        Message muted = mail("ada@acme.com", "Muted", 1);
        Message old = mail("bob@acme.com", "Old", 60 * 48);
        filing.set(owner, muted.getThread().getConversationKey(), null, true);

        assertThat(newMailPush.notesFor(List.of(muted.getId(), old.getId()))).isEmpty();
    }

    @Test
    void manyChatsAtOnceMakeOneNote() throws Exception {
        List<Long> ids = new ArrayList<>();
        for (String name : List.of("ann", "ben", "cat", "dan")) {
            ids.add(mail(name + "@acme.com", "Hi", ids.size()).getId());
        }
        assertThat(newMailPush.notesFor(ids)).singleElement().satisfies(note -> {
            assertThat(note.title()).isEqualTo("4 chats have new messages");
            assertThat(note.body()).isEqualTo("From ann@acme.com, ben@acme.com, cat@acme.com and others");
        });
    }

    @Test
    void ownSentMailNotifiesNobody() throws Exception {
        subscribe(ENDPOINT, 204);
        newMailPush.onNewMail(new NewMailEvent(owner.getId(), 1, List.of("k"), List.of(1L), List.of()));
        verify(sender, never()).post(any());
    }

    private void subscribe(String endpoint, int expected) throws Exception {
        mockMvc.perform(post("/push/subscribe").with(csrf())
                        .param("endpoint", endpoint).param("p256dh", KEY).param("auth", AUTH))
                .andExpect(status().is(expected));
    }

    private Message mail(String from, String text, int minutesAgo) throws Exception {
        MimeMessage mail = new MimeMessage((Session) null);
        mail.setFrom(new InternetAddress(from));
        mail.setRecipients(jakarta.mail.Message.RecipientType.TO, "push@example.com");
        mail.setSubject("Subject " + ++mails);
        mail.setText(text);
        mail.setSentDate(Date.from(Instant.now().minus(minutesAgo, ChronoUnit.MINUTES)));
        mail.saveChanges();
        mail.setHeader("Message-ID", "<push-" + mails + "@acme.com>");
        return imports.importMessage(mail, owner).orElseThrow();
    }
}

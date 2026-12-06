package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.MailAccount;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.NewMailEvent;
import com.emailmessenger.repository.MailAccountRepository;
import com.emailmessenger.service.SettingsChangedEvent;
import com.emailmessenger.web.ChatEventStream;
import com.emailmessenger.web.ConversationChangedEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** docs/API.md §5.24. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@RecordApplicationEvents
class ApiEventsIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired ChatEventStream eventStream;
    @Autowired MailAccountRepository mailAccounts;
    @Autowired ApplicationEvents applicationEvents;

    private User owner;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        String json = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ApiDtos.LoginRequest("ada@example.com", "correct-horse", "Pixel 9"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        token = objectMapper.readTree(json).get("token").asText();
    }

    @Test
    void streamDeliversTheUsersNewMailEventsWithConversationKeys() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/events")
                        .header("Authorization", "Bearer " + token)
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andReturn();

        eventStream.onNewMail(new NewMailEvent(owner.getId() + 1, 9, List.of("someone-else")));
        eventStream.onNewMail(new NewMailEvent(owner.getId(), 2,
                List.of("154e1e0a1872533ddf397a16e5a65dcf")));

        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getContentType()).startsWith(MediaType.TEXT_EVENT_STREAM_VALUE);
        assertThat(body).contains("event:new-mail")
                .contains("data:{\"imported\":2,\"conversationKeys\":[\"154e1e0a1872533ddf397a16e5a65dcf\"]}")
                .doesNotContain("someone-else");
    }

    @Test
    void streamDeliversSendsAndReadsUnderTheirOwnNames() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/events")
                        .header("Authorization", "Bearer " + token)
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andReturn();

        eventStream.onConversationChanged(new ConversationChangedEvent(
                owner.getId(), ConversationChangedEvent.Kind.SENT, List.of("k1")));
        eventStream.onConversationChanged(new ConversationChangedEvent(
                owner.getId(), ConversationChangedEvent.Kind.READ, List.of("k2")));

        assertThat(result.getResponse().getContentAsString())
                .contains("event:message-sent\ndata:{\"conversationKeys\":[\"k1\"]}")
                .contains("event:conversation-read\ndata:{\"conversationKeys\":[\"k2\"]}");
    }

    @Test
    void streamDeliversMailboxAndAccountChanges() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/events")
                        .header("Authorization", "Bearer " + token)
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andReturn();

        eventStream.onSettingsChanged(SettingsChangedEvent.mailboxes(owner.getId()));
        eventStream.onSettingsChanged(SettingsChangedEvent.account(owner.getId()));
        eventStream.onSettingsChanged(SettingsChangedEvent.account(owner.getId() + 1));

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("event:mailboxes-changed\ndata:{}")
                .contains("event:account-changed\ndata:{}");
        assertThat(body.split("event:account-changed", -1)).hasSize(2);
    }

    @Test
    void mailboxEditsPublishMailboxesChanged() throws Exception {
        MailAccount account = mailAccounts.save(new MailAccount(owner, "imap.example.com", 993, true,
                "ada@example.com", "ciphertext"));
        applicationEvents.clear();

        putJson("/api/v1/mailboxes/" + account.getId() + "/signature", Map.of("signature", "Ada"));
        putJson("/api/v1/mailboxes/preferences", Map.of("defaultMailboxId", account.getId()));
        mockMvc.perform(delete("/api/v1/mailboxes/" + account.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        assertThat(settingsEvents()).containsExactly(
                SettingsChangedEvent.mailboxes(owner.getId()),
                SettingsChangedEvent.mailboxes(owner.getId()),
                SettingsChangedEvent.mailboxes(owner.getId()));
    }

    @Test
    void accountEditsAndDeviceChangesPublishAccountChanged() throws Exception {
        // The sign-in in setUp added a device.
        assertThat(settingsEvents()).containsExactly(SettingsChangedEvent.account(owner.getId()));
        applicationEvents.clear();

        putJson("/api/v1/account/profile", Map.of("displayName", "Ada King"));
        mockMvc.perform(post("/api/v1/account/devices/sign-out-others")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().is2xxSuccessful());
        mockMvc.perform(post("/api/v1/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        // Signing out others with no other device changes nothing.
        assertThat(settingsEvents()).containsExactly(
                SettingsChangedEvent.account(owner.getId()),
                SettingsChangedEvent.account(owner.getId()));
    }

    @Test
    void failedEditsPublishNothing() throws Exception {
        applicationEvents.clear();

        mockMvc.perform(put("/api/v1/account/profile")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("displayName", "x".repeat(101)))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/mailboxes/preferences")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("defaultMailboxId", 999_999))))
                .andExpect(status().isNotFound());

        assertThat(settingsEvents()).isEmpty();
    }

    private void putJson(String path, Object body) throws Exception {
        mockMvc.perform(put(path)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    private List<SettingsChangedEvent> settingsEvents() {
        return applicationEvents.stream(SettingsChangedEvent.class).toList();
    }

    @Test
    void streamRequiresAToken() throws Exception {
        mockMvc.perform(get("/api/v1/events").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/events")
                        .header("Authorization", "Bearer not-a-token")
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isUnauthorized());
    }
}

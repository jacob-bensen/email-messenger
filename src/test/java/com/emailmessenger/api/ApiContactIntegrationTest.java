package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.service.ConversationKeyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** docs/API.md §5.27, and where the typed name shows (§5.5, §5.6). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiContactIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired ConversationKeyService keyService;
    @Autowired EmailThreadRepository threads;
    @Autowired MessageRepository messages;
    @Autowired ParticipantRepository participants;
    @Autowired EntityManager em;

    private String token;
    private String key;

    @BeforeEach
    void setUp() throws Exception {
        User owner = userService.register("me@example.com", "correct-horse", "Me");
        Participant me = participants.save(new Participant(owner, "me@example.com", "Me"));
        Participant ada = participants.save(new Participant(owner, "ada@acme.com", "Ada Lovelace"));
        EmailThread thread = threads.save(new EmailThread(owner, "Lunch", null));
        Message message = new Message(thread, ada, "Lunch",
                "Pizza?\n-- \nAda Lovelace\nHead of Research\nM: +44 7700 900123", null,
                LocalDateTime.of(2026, 1, 1, 9, 0));
        message.addRecipient(me, RecipientType.TO);
        thread.addMessage(messages.save(message), true);
        key = keyService.keyFor(List.of("ada@acme.com"), Set.of("me@example.com"));
        thread.setConversationKey(key);
        threads.saveAndFlush(thread);
        String json = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ApiDtos.LoginRequest("me@example.com", "correct-horse", null))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        token = objectMapper.readTree(json).get("token").asText();
    }

    @Test
    void aTypedNameShowsEverywhereAndCanBeRemoved() throws Exception {
        rename("{\"email\":\"Ada@acme.com\",\"displayName\":\" 🌻 Mum \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$.email").value("ada@acme.com"))
                .andExpect(jsonPath("$.displayName").value("🌻 Mum"))
                .andExpect(jsonPath("$.nameFromSignature").value(false))
                .andExpect(jsonPath("$.renamed").value(true))
                .andExpect(jsonPath("$.nameFromMail").value("Ada Lovelace"))
                .andExpect(jsonPath("$.initials").value("🌻M"))
                .andExpect(jsonPath("$.label").value("🌻 Mum"));
        em.flush();
        em.clear();

        api("/api/v1/conversations")
                .andExpect(jsonPath("$.items[0].title").value("🌻 Mum"))
                .andExpect(jsonPath("$.items[0].initials").value("🌻M"));
        for (String q : List.of("mum", "lovelace")) {
            api("/api/v1/conversations?q=" + q).andExpect(jsonPath("$.items", hasSize(1)));
        }
        api("/api/v1/conversations/" + key)
                .andExpect(jsonPath("$.title").value("🌻 Mum"))
                .andExpect(jsonPath("$.runs[0].sender.displayName").value("🌻 Mum"))
                .andExpect(jsonPath("$.members[0].renamed").value(true))
                .andExpect(jsonPath("$.members[0].nameFromMail").value("Ada Lovelace"))
                // Read with their own name: "Ada Lovelace" is not a job title.
                .andExpect(jsonPath("$.members[0].signature.title").value("Head of Research"))
                .andExpect(jsonPath("$.members[0].signature.company").value(nullValue()));

        rename("{\"email\":\"ada@acme.com\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Ada Lovelace"))
                .andExpect(jsonPath("$.renamed").value(false))
                .andExpect(jsonPath("$.nameFromMail").value(nullValue()));
        api("/api/v1/conversations/" + key)
                .andExpect(jsonPath("$.title").value("Ada Lovelace"))
                .andExpect(jsonPath("$.members[0].renamed").value(false))
                .andExpect(jsonPath("$.members[0].nameFromMail").value(nullValue()));
    }

    @Test
    void refusesUnknownPeopleOwnAddressesAndBadNames() throws Exception {
        for (String email : List.of("nobody@acme.com", "me@example.com")) {
            rename("{\"email\":\"" + email + "\",\"displayName\":\"X\"}")
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("not_found"));
        }
        for (String body : List.of("", "{\"displayName\":\"X\"}", "{\"email\":\" \"}",
                "{\"email\":\"ada@acme.com\",\"displayName\":\"" + "x".repeat(101) + "\"}")) {
            rename(body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("validation_failed"));
        }
        mockMvc.perform(put("/api/v1/contacts/name").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions rename(String body) throws Exception {
        return mockMvc.perform(put("/api/v1/contacts/name").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions api(String path) throws Exception {
        return mockMvc.perform(get(path).header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    }
}

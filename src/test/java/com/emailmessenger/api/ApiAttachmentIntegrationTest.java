package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.service.AttachmentStorage;
import com.emailmessenger.service.ConversationKeyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** docs/API.md §5.25 and the website's §3 download link, which share {@link AttachmentStorage}. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiAttachmentIntegrationTest {

    private static final byte[] PDF = "%PDF-1.4 menu".getBytes(StandardCharsets.US_ASCII);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired ConversationKeyService keyService;
    @Autowired OwnerAddressService ownerAddressService;
    @Autowired EmailThreadRepository threads;
    @Autowired MessageRepository messages;
    @Autowired ParticipantRepository participants;
    @Autowired AttachmentStorage storage;
    @PersistenceContext EntityManager em;

    private User owner;
    private String token;
    private String key;
    private long storedId;
    private long metadataOnlyId;

    @BeforeEach
    void setUp() throws Exception {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        Participant me = participants.save(new Participant("ada@example.com", "Ada Lovelace"));
        Participant bob = participants.save(new Participant("bob@acme.com", "Bob"));

        EmailThread thread = threads.save(new EmailThread(owner, "Lunch", "<lunch@x>"));
        Message m = new Message(thread, bob, "Lunch", "menu attached", null, LocalDateTime.of(2026, 11, 1, 9, 0));
        m.addRecipient(me, RecipientType.TO);
        Attachment stored = new Attachment(m, "menü.pdf", "application/pdf", 999L, null);
        Attachment metadataOnly = new Attachment(m, "huge.mov", "video/quicktime", 50_000_000L, null);
        m.addAttachment(stored);
        m.addAttachment(metadataOnly);
        thread.addMessage(messages.save(m), true);
        storage.store(stored, PDF);
        thread.setConversationKey(keyService.compute(thread, ownerAddressService.addressesFor(owner)));
        threads.saveAndFlush(thread);
        em.flush();
        em.clear();
        key = thread.getConversationKey();
        storedId = stored.getId();
        metadataOnlyId = metadataOnly.getId();

        String json = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ApiDtos.LoginRequest("ada@example.com", "correct-horse", null))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        token = objectMapper.readTree(json).get("token").asText();
    }

    @Test
    void conversationListsAttachmentIdsAndDownloadability() throws Exception {
        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].id").value(storedId))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].filename").value("menü.pdf"))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].sizeBytes").value(PDF.length))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[0].downloadable").value(true))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[1].id").value(metadataOnlyId))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[1].sizeBytes").value(50_000_000L))
                .andExpect(jsonPath("$.runs[0].messages[0].attachments[1].downloadable").value(false));
    }

    @Test
    void downloadsStoredBytesWithSafeHeaders() throws Exception {
        mockMvc.perform(get("/api/v1/attachments/" + storedId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF))
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Length", String.valueOf(PDF.length)))
                .andExpect(header().string("Content-Disposition", containsString("attachment;")))
                .andExpect(header().string("Content-Disposition", containsString("filename*=UTF-8''men%C3%BC.pdf")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox"))
                .andExpect(header().string("Cache-Control", containsString("no-store")));
    }

    @Test
    void metadataOnlyAttachmentIsNotStored() throws Exception {
        mockMvc.perform(get("/api/v1/attachments/" + metadataOnlyId).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("attachment_not_stored"));
    }

    @Test
    void anotherUsersAttachmentIsNotFound() throws Exception {
        userService.register("eve@example.com", "correct-horse", "Eve");
        String json = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ApiDtos.LoginRequest("eve@example.com", "correct-horse", null))))
                .andReturn().getResponse().getContentAsString();
        String eve = objectMapper.readTree(json).get("token").asText();

        mockMvc.perform(get("/api/v1/attachments/" + storedId).header("Authorization", "Bearer " + eve))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
    }

    @Test
    void requiresBearerTokenAndIntegerId() throws Exception {
        mockMvc.perform(get("/api/v1/attachments/" + storedId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("unauthorized"));
        mockMvc.perform(get("/api/v1/attachments/abc").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
    }

    @Test
    void websiteLinkServesTheSameBytesToTheSignedInOwner() throws Exception {
        mockMvc.perform(get("/chats/attachments/" + storedId).with(user("ada@example.com")))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        mockMvc.perform(get("/chats/attachments/" + metadataOnlyId).with(user("ada@example.com")))
                .andExpect(status().isNotFound());
    }

    @Test
    void websiteChipLinksOnlyDownloadableAttachments() throws Exception {
        mockMvc.perform(get("/chats/" + key).with(user("ada@example.com")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/chats/attachments/" + storedId)))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        containsString("/chats/attachments/" + metadataOnlyId))));
    }
}

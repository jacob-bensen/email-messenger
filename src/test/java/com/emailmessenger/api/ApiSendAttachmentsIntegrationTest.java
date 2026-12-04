package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.service.ConversationKeyService;
import com.emailmessenger.service.OutgoingAttachment;
import com.emailmessenger.service.ReplyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** docs/API.md §5.8.2: the multipart send variant. SMTP is mocked at {@link ReplyService}. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiSendAttachmentsIntegrationTest {

    private static final byte[] MENU = "%PDF-1.4 pizza menu".getBytes(StandardCharsets.UTF_8);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired ConversationKeyService keyService;
    @Autowired OwnerAddressService ownerAddressService;
    @Autowired EmailThreadRepository threads;
    @Autowired MessageRepository messages;
    @Autowired ParticipantRepository participants;
    @PersistenceContext EntityManager em;
    @MockitoBean ReplyService replyService;

    private User owner;
    private String token;
    private EmailThread lunch;

    @BeforeEach
    void setUp() throws Exception {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        Participant me = participants.save(new Participant("ada@example.com", "Ada Lovelace"));
        Participant bob = participants.save(new Participant("bob@acme.com", "Bob Builder"));
        String json = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ApiDtos.LoginRequest("ada@example.com", "correct-horse", null))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        token = objectMapper.readTree(json).get("token").asText();
        lunch = threads.save(new EmailThread(owner, "Lunch", "<lunch@x>"));
        Message m = new Message(lunch, bob, "Lunch", "Pizza at noon?", null, LocalDateTime.of(2026, 11, 16, 9, 30));
        m.setMessageIdHeader("<lunch@x>");
        m.addRecipient(me, RecipientType.TO);
        lunch.addMessage(messages.save(m), true);
        lunch.setConversationKey(keyService.compute(lunch, ownerAddressService.addressesFor(owner)));
        threads.saveAndFlush(lunch);
        em.flush();
        em.clear();
    }

    @Test
    void aReplyWithAFileSendsItAndTheBubbleCanDownloadIt() throws Exception {
        String key = lunch.getConversationKey();
        send(messages(key, Map.of("body", "Menu attached", "asReply", true))
                .file(new MockMultipartFile("attachments", "menu.pdf", "application/pdf", MENU)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(key))
                .andExpect(jsonPath("$.threadId").value(lunch.getId()));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> files = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendReply(any(), eq("Menu attached"), files.capture(),
                eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString());
        assertThat(files.getValue()).singleElement().satisfies(f -> {
            assertThat(f.filename()).isEqualTo("menu.pdf");
            assertThat(f.contentType()).isEqualTo("application/pdf");
            assertThat(f.content()).isEqualTo(MENU);
        });

        em.flush();
        em.clear();
        String detail = mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.runs[1].outbound").value(true))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].filename").value("menu.pdf"))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].downloadable").value(true))
                .andReturn().getResponse().getContentAsString();
        long attachmentId = objectMapper.readTree(detail)
                .at("/runs/1/messages/0/attachments/0/id").asLong();
        mockMvc.perform(get("/api/v1/attachments/" + attachmentId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().bytes(MENU));
    }

    @Test
    void anAttachmentOnlyMessageNeedsNoBody() throws Exception {
        send(messages(lunch.getConversationKey(), Map.of("asReply", true))
                .file(new MockMultipartFile("attachments", "menu.pdf", "application/pdf", MENU)))
                .andExpect(status().isCreated());

        verify(replyService).sendReply(any(), eq(""), anyList(), anyList(), any(), anyString());
    }

    @Test
    void emptyFilePartsAreSkippedSoABlankBodyIsStillRejected() throws Exception {
        send(messages(lunch.getConversationKey(), Map.of("body", " "))
                .file(new MockMultipartFile("attachments", "empty.txt", "text/plain", new byte[0])))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"))
                .andExpect(jsonPath("$.error.message").value("Add a message or an attachment."));
        verifyNoInteractions(replyService);
    }

    @Test
    void aMissingOrNonJsonRequestPartIsAValidationError() throws Exception {
        send(multipart("/api/v1/conversations/" + lunch.getConversationKey() + "/messages")
                .file(new MockMultipartFile("attachments", "menu.pdf", "application/pdf", MENU)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        send(multipart("/api/v1/conversations/" + lunch.getConversationKey() + "/messages")
                .file(new MockMultipartFile("request", "", "text/plain", "body=hi".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        verifyNoInteractions(replyService);
    }

    @Test
    void startingAConversationCarriesTheFiles() throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/conversations");
        request.file(json(Map.of("to", List.of("cy@acme.com"), "subject", "Photos")))
                .file(new MockMultipartFile("attachments", "a.jpg", "image/jpeg", new byte[]{1, 2, 3}))
                .file(new MockMultipartFile("attachments", "b.png", "image/png", new byte[]{4, 5}));
        send(request).andExpect(status().isCreated());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> files = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendNewEmail(eq("Photos"), eq(""), files.capture(), eq(List.of("cy@acme.com")),
                eq("ada@example.com"), anyString());
        assertThat(files.getValue()).extracting(OutgoingAttachment::filename).containsExactly("a.jpg", "b.png");
    }

    @Test
    void theIdempotencyFingerprintCoversTheFiles() throws Exception {
        String key = lunch.getConversationKey();
        Map<String, Object> body = Map.of("body", "Menu", "asReply", true);
        send(messages(key, body).file(new MockMultipartFile("attachments", "menu.pdf", "application/pdf", MENU))
                .header("Idempotency-Key", "k-1"))
                .andExpect(status().isCreated());
        // Same file again: a replay, nothing sent.
        send(messages(key, body).file(new MockMultipartFile("attachments", "menu.pdf", "application/pdf", MENU))
                .header("Idempotency-Key", "k-1"))
                .andExpect(status().isCreated());
        // Different bytes under the same key: a different message.
        send(messages(key, body).file(new MockMultipartFile("attachments", "menu.pdf", "application/pdf",
                        "other".getBytes(StandardCharsets.UTF_8)))
                .header("Idempotency-Key", "k-1"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("idempotency_key_reused"));

        verify(replyService, times(1)).sendReply(any(), anyString(), anyList(), anyList(), any(), anyString());
    }

    private MockMultipartHttpServletRequestBuilder messages(String key, Map<String, Object> body) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/conversations/" + key + "/messages");
        request.file(json(body));
        return request;
    }

    private MockMultipartFile json(Map<String, Object> body) throws Exception {
        return new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsBytes(body));
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }
}

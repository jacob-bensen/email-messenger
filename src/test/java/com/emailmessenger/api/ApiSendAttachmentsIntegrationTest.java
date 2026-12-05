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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** docs/API.md §5.8.2. SMTP is mocked at {@link ReplyService}; recording and storage are real. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiSendAttachmentsIntegrationTest {

    private static final byte[] PDF = "%PDF-1.4 lunch menu".getBytes(StandardCharsets.US_ASCII);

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
    private String bobKey;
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

        lunch = threads.save(new EmailThread(owner, "Lunch", "<Lunch@x>"));
        Message m = new Message(lunch, bob, "Lunch", "Pizza at noon?", null, LocalDateTime.of(2026, 11, 16, 9, 30));
        m.setMessageIdHeader("<Lunch@x>");
        m.addRecipient(me, RecipientType.TO);
        lunch.addMessage(messages.save(m), true);
        lunch.setConversationKey(keyService.compute(lunch, ownerAddressService.addressesFor(owner)));
        threads.saveAndFlush(lunch);
        bobKey = lunch.getConversationKey();
        em.flush();
        em.clear();
    }

    @Test
    void aReplyCarriesItsFilesAndStoresThemForDownload() throws Exception {
        sendMultipart(bobKey, Map.of("body", "Menu attached", "asReply", true),
                file("menu.pdf", "application/pdf", PDF))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.threadId").value(lunch.getId()));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> sent = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendReply(any(), eq("Menu attached"), sent.capture(),
                eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString());
        assertThat(sent.getValue()).singleElement().satisfies(f -> {
            assertThat(f.filename()).isEqualTo("menu.pdf");
            assertThat(f.contentType()).isEqualTo("application/pdf");
            assertThat(f.content()).isEqualTo(PDF);
        });

        em.flush();
        em.clear();
        String json = mockMvc.perform(get("/api/v1/conversations/" + bobKey)
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.runs[1].outbound").value(true))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].filename").value("menu.pdf"))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].sizeBytes").value(PDF.length))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].downloadable").value(true))
                .andReturn().getResponse().getContentAsString();
        long attachmentId = objectMapper.readTree(json)
                .at("/runs/1/messages/0/attachments/0/id").asLong();
        mockMvc.perform(get("/api/v1/attachments/" + attachmentId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF));
    }

    @Test
    void aNewConversationCanBeJustAFile() throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/conversations");
        request.file(json(Map.of("to", List.of("cy@acme.com"), "subject", "Photo")));
        request.file(file("C:\\Users\\ada\\cat.jpg", null, new byte[] {1, 2, 3}));
        mockMvc.perform(request.header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> sent = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendNewEmail(eq("Photo"), eq(""), sent.capture(),
                eq(List.of("cy@acme.com")), eq("ada@example.com"), anyString());
        assertThat(sent.getValue()).singleElement().satisfies(f -> {
            assertThat(f.filename()).isEqualTo("cat.jpg");
            assertThat(f.contentType()).isEqualTo("application/octet-stream");
        });
    }

    @Test
    void aBlankBodyNeedsAFileAndEmptyPartsDoNotCount() throws Exception {
        sendMultipart(bobKey, Map.of("body", " ", "asReply", true), file("empty.txt", "text/plain", new byte[0]))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"))
                .andExpect(jsonPath("$.error.message").value("Add a message or an attachment."));
        verifyNoInteractions(replyService);
    }

    @Test
    void aMultipartSendWithoutItsRequestPartIsInvalid() throws Exception {
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(file("menu.pdf", "application/pdf", PDF))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        verifyNoInteractions(replyService);
    }

    @Test
    void theIdempotencyFingerprintCoversTheFiles() throws Exception {
        Map<String, Object> body = Map.of("body", "Menu", "asReply", true);
        String first = sendMultipart(bobKey, "k-1", body, file("menu.pdf", "application/pdf", PDF))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        sendMultipart(bobKey, "k-1", body, file("menu.pdf", "application/pdf", PDF))
                .andExpect(status().isCreated())
                .andExpect(content().json(first));
        sendMultipart(bobKey, "k-1", body, file("menu.pdf", "application/pdf", "other".getBytes()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("idempotency_key_reused"));
        verify(replyService, times(1)).sendReply(any(), anyString(), anyList(), anyList(), anyString(), anyString());
    }

    private ResultActions sendMultipart(String key, Map<String, Object> body, MockMultipartFile... files)
            throws Exception {
        return sendMultipart(key, null, body, files);
    }

    private ResultActions sendMultipart(String key, String idempotencyKey, Map<String, Object> body,
                                        MockMultipartFile... files) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/conversations/" + key + "/messages");
        request.file(json(body));
        for (MockMultipartFile f : files) {
            request.file(f);
        }
        request.header("Authorization", "Bearer " + token);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mockMvc.perform(request);
    }

    private MockMultipartFile json(Object body) throws Exception {
        return new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsBytes(body));
    }

    private static MockMultipartFile file(String name, String type, byte[] content) {
        return new MockMultipartFile("attachments", name, type, content);
    }
}

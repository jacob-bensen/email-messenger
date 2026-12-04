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

/** docs/API.md §5.8.2: multipart sends. SMTP is mocked at {@link ReplyService}; recording is real. */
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
                        .content("{\"email\":\"ada@example.com\",\"password\":\"correct-horse\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        token = objectMapper.readTree(json).get("token").asText();

        lunch = threads.save(new EmailThread(owner, "Lunch", "<Lunch@x>"));
        Message m = new Message(lunch, bob, "Lunch", "Pizza at noon?", null, LocalDateTime.of(2026, 12, 3, 9, 30));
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
    void aFileOnlyReplyIsSentAsAnAttachmentAndRecordedDownloadable() throws Exception {
        sendTo(bobKey, Map.of("asReply", true), file("menu.pdf", "application/pdf", PDF))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(bobKey))
                .andExpect(jsonPath("$.threadId").value(lunch.getId()));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> sent = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendReply(any(ReplyService.Threading.class), eq(""), sent.capture(),
                eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString());
        assertThat(sent.getValue()).singleElement().satisfies(a -> {
            assertThat(a.filename()).isEqualTo("menu.pdf");
            assertThat(a.contentType()).isEqualTo("application/pdf");
            assertThat(a.content()).isEqualTo(PDF);
        });

        em.flush();
        em.clear();
        String detail = mockMvc.perform(get("/api/v1/conversations/" + bobKey)
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.runs[1].outbound").value(true))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].filename").value("menu.pdf"))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].sizeBytes").value(PDF.length))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].downloadable").value(true))
                .andReturn().getResponse().getContentAsString();
        long attachmentId = objectMapper.readTree(detail)
                .at("/runs/1/messages/0/attachments/0/id").asLong();
        mockMvc.perform(get("/api/v1/attachments/" + attachmentId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF));
    }

    @Test
    void startingAConversationCarriesFilesInOrderWithTheirPathsStripped() throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/conversations");
        request.file(json(Map.of("to", List.of("cy@acme.com"), "subject", "Photos", "body", "Here")))
                .file(file("C:\\Users\\ada\\one.jpg", "image/jpeg", new byte[] {1, 2}))
                .file(file("two.txt", "text/plain", "hi".getBytes(StandardCharsets.UTF_8)))
                .file(file("empty.bin", "application/octet-stream", new byte[0]))
                .header("Authorization", "Bearer " + token);

        mockMvc.perform(request).andExpect(status().isCreated()).andExpect(jsonPath("$.key").isString());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> sent = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendNewEmail(eq("Photos"), eq("Here"), sent.capture(), eq(List.of("cy@acme.com")),
                eq("ada@example.com"), anyString());
        assertThat(sent.getValue()).extracting(OutgoingAttachment::filename).containsExactly("one.jpg", "two.txt");
    }

    @Test
    void withoutAFileTheBodyIsStillRequired() throws Exception {
        sendTo(bobKey, Map.of("body", "  "), file("empty.bin", "application/octet-stream", new byte[0]))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        verifyNoInteractions(replyService);
    }

    @Test
    void aMissingMessagePartIsAValidationError() throws Exception {
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(file("menu.pdf", "application/pdf", PDF))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        verifyNoInteractions(replyService);
    }

    @Test
    void aFileOverTenMegabytesIsTooLargeAndNothingIsSent() throws Exception {
        sendTo(bobKey, Map.of("body", "big"), file("big.bin", "application/octet-stream", new byte[10 * 1024 * 1024 + 1]))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error.code").value("attachment_too_large"));
        verifyNoInteractions(replyService);
    }

    @Test
    void attachmentsArePartOfTheIdempotencyFingerprint() throws Exception {
        String first = sendTo(bobKey, "k-files", Map.of("body", "menu"), file("menu.pdf", "application/pdf", PDF))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        sendTo(bobKey, "k-files", Map.of("body", "menu"), file("menu.pdf", "application/pdf", PDF))
                .andExpect(status().isCreated())
                .andExpect(content().json(first, true));
        sendTo(bobKey, "k-files", Map.of("body", "menu"), file("menu.pdf", "application/pdf", new byte[] {9}))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("idempotency_key_reused"));
        verify(replyService, times(1)).sendNewEmail(anyString(), anyString(), anyList(), anyList(), any(), anyString());
    }

    private ResultActions sendTo(String key, Map<String, Object> message, MockMultipartFile... files) throws Exception {
        return sendTo(key, null, message, files);
    }

    private ResultActions sendTo(String key, String idempotencyKey, Map<String, Object> message,
                                 MockMultipartFile... files) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/conversations/" + key + "/messages");
        request.file(json(message));
        for (MockMultipartFile f : files) {
            request.file(f);
        }
        request.header("Authorization", "Bearer " + token);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mockMvc.perform(request);
    }

    private MockMultipartFile json(Map<String, Object> message) throws Exception {
        return new MockMultipartFile("message", "", MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsBytes(message));
    }

    private static MockMultipartFile file(String name, String type, byte[] bytes) {
        return new MockMultipartFile("attachments", name, type, bytes);
    }
}

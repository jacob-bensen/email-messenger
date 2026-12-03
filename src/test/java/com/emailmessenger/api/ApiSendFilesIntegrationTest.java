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

/** docs/API.md §5.8.2. SMTP is mocked at {@link ReplyService}; recording and storage are real. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiSendFilesIntegrationTest {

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
    void aReplyWithFilesSendsThemAndRecordsDownloadableAttachments() throws Exception {
        String json = sendWithFiles(Map.of("body", "Menu attached", "asReply", true),
                        file("C:\\Users\\ada\\menu.pdf", "application/pdf", PDF),
                        file("notes.txt", "text/plain", "bring cash".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(bobKey))
                .andExpect(jsonPath("$.threadId").value(lunch.getId()))
                .andReturn().getResponse().getContentAsString();

        List<OutgoingAttachment> sent = captureReplyAttachments();
        assertThat(sent).extracting(OutgoingAttachment::filename).containsExactly("menu.pdf", "notes.txt");
        assertThat(sent.get(0).contentType()).isEqualTo("application/pdf");
        assertThat(sent.get(0).content()).isEqualTo(PDF);

        long messageId = objectMapper.readTree(json).get("messageId").asLong();
        em.flush();
        em.clear();
        String detail = mockMvc.perform(get("/api/v1/conversations/" + bobKey)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runs[1].messages[0].id").value(messageId))
                .andExpect(jsonPath("$.runs[1].messages[0].bodyText").value("Menu attached"))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].filename").value("menu.pdf"))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].downloadable").value(true))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[1].filename").value("notes.txt"))
                .andReturn().getResponse().getContentAsString();
        long attachmentId = objectMapper.readTree(detail)
                .at("/runs/1/messages/0/attachments/0/id").asLong();
        mockMvc.perform(get("/api/v1/attachments/" + attachmentId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF));
    }

    @Test
    void filesAloneAreAMessageButNothingAtAllIsNot() throws Exception {
        sendWithFiles(Map.of("asReply", true), file("menu.pdf", "application/pdf", PDF))
                .andExpect(status().isCreated());
        verify(replyService).sendReply(any(), eq(""), anyList(), anyList(), anyString(), anyString());

        sendWithFiles(Map.of("body", "  "), file("empty.txt", "text/plain", new byte[0]))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
    }

    @Test
    void aMissingOrMalformedRequestPartIsRejectedWithoutSending() throws Exception {
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(file("menu.pdf", "application/pdf", PDF))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(file("menu.pdf", "application/pdf", PDF))
                        .param("request", "{not json")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        verifyNoInteractions(replyService);
    }

    @Test
    void startingAConversationCanCarryFiles() throws Exception {
        String expected = keyService.keyFor(List.of("cy@acme.com"), ownerAddressService.addressesFor(owner));

        mockMvc.perform(multipart("/api/v1/conversations")
                        .file(file("plan.pdf", "application/pdf", PDF))
                        .param("request", objectMapper.writeValueAsString(
                                Map.of("to", List.of("cy@acme.com"), "subject", "Plan", "body", "See attached")))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(expected));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> files = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendNewEmail(eq("Plan"), eq("See attached"), files.capture(),
                eq(List.of("cy@acme.com")), eq("ada@example.com"), anyString());
        assertThat(files.getValue()).extracting(OutgoingAttachment::filename).containsExactly("plan.pdf");
    }

    @Test
    void theIdempotencyFingerprintCoversTheFiles() throws Exception {
        Map<String, Object> body = Map.of("body", "Menu", "asReply", true);
        String first = sendWithFiles("menu-1", body, file("menu.pdf", "application/pdf", PDF))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        sendWithFiles("menu-1", body, file("menu.pdf", "application/pdf", PDF))
                .andExpect(status().isCreated())
                .andExpect(content().json(first));
        sendWithFiles("menu-1", body, file("menu.pdf", "application/pdf",
                        "%PDF-1.4 dinner".getBytes(StandardCharsets.US_ASCII)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("idempotency_key_reused"));

        verify(replyService, times(1)).sendReply(any(), anyString(), anyList(), anyList(), anyString(), anyString());
    }

    @Test
    void aMultipartSendWithoutFilesMatchesItsJsonRetry() throws Exception {
        Map<String, Object> body = Map.of("body", "hi", "asReply", true);
        String first = sendWithFiles("plain-1", body)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        mockMvc.perform(post("/api/v1/conversations/" + bobKey + "/messages")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "plain-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andExpect(content().json(first));
        verify(replyService, times(1)).sendReply(any(), anyString(), anyList(), anyList(), anyString(), anyString());
    }

    @Test
    void sendingFilesRequiresABearerToken() throws Exception {
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(file("menu.pdf", "application/pdf", PDF))
                        .param("request", "{\"body\":\"hi\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("unauthorized"));
        verifyNoInteractions(replyService);
    }

    private List<OutgoingAttachment> captureReplyAttachments() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> files = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendReply(any(), anyString(), files.capture(), anyList(), anyString(), anyString());
        return files.getValue();
    }

    private static MockMultipartFile file(String name, String type, byte[] bytes) {
        return new MockMultipartFile("files", name, type, bytes);
    }

    private ResultActions sendWithFiles(Map<String, Object> body, MockMultipartFile... files) throws Exception {
        return sendWithFiles(null, body, files);
    }

    private ResultActions sendWithFiles(String idempotencyKey, Map<String, Object> body,
                                        MockMultipartFile... files) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/conversations/" + bobKey + "/messages");
        for (MockMultipartFile f : files) {
            request.file(f);
        }
        request.param("request", objectMapper.writeValueAsString(body))
                .header("Authorization", "Bearer " + token);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mockMvc.perform(request);
    }
}

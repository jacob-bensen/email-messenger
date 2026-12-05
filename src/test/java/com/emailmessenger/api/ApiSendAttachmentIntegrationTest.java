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
import com.fasterxml.jackson.databind.JsonNode;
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
class ApiSendAttachmentIntegrationTest {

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
    void aReplyWithAFileSendsItAndRecordsADownloadableAttachment() throws Exception {
        sendFiles(bobKey, Map.of("body", "Menu attached", "asReply", true),
                new MockMultipartFile("files", "menu.pdf", "application/pdf", PDF))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.threadId").value(lunch.getId()));

        ArgumentCaptor<List<OutgoingAttachment>> sent = filesCaptor();
        verify(replyService).sendReply(any(), eq("Menu attached"), sent.capture(),
                eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString());
        assertThat(sent.getValue()).singleElement().satisfies(file -> {
            assertThat(file.filename()).isEqualTo("menu.pdf");
            assertThat(file.contentType()).isEqualTo("application/pdf");
            assertThat(file.content()).isEqualTo(PDF);
        });

        em.flush();
        em.clear();
        String json = mockMvc.perform(get("/api/v1/conversations/" + bobKey)
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.runs[1].outbound").value(true))
                .andExpect(jsonPath("$.runs[1].messages[0].bodyText").value("Menu attached"))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].filename").value("menu.pdf"))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].sizeBytes").value(PDF.length))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].downloadable").value(true))
                .andReturn().getResponse().getContentAsString();
        long attachmentId = objectMapper.readTree(json).at("/runs/1/messages/0/attachments/0/id").asLong();

        mockMvc.perform(get("/api/v1/attachments/" + attachmentId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF));
    }

    @Test
    void filesAloneAreEnoughButAnEmptyMultipartSendIsRejected() throws Exception {
        sendFiles(bobKey, Map.of("body", " "),
                new MockMultipartFile("files", "photo.jpg", "image/jpeg", new byte[] {1, 2, 3}))
                .andExpect(status().isCreated());

        sendFiles(bobKey, Map.of("body", ""),
                new MockMultipartFile("files", "empty.txt", "text/plain", new byte[0]))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"))
                .andExpect(jsonPath("$.error.message").value("Add a message or an attachment."));
        verify(replyService, times(1)).sendNewEmail(anyString(), anyString(), anyList(), anyList(), any(),
                anyString());
    }

    @Test
    void zeroBytePartsAreIgnoredAndAMissingFilenameBecomesAttachment() throws Exception {
        sendFiles(bobKey, Map.of("body", "two files?"),
                new MockMultipartFile("files", "empty.txt", "text/plain", new byte[0]),
                new MockMultipartFile("files", "", null, new byte[] {9}))
                .andExpect(status().isCreated());

        ArgumentCaptor<List<OutgoingAttachment>> sent = filesCaptor();
        verify(replyService).sendNewEmail(eq("(no subject)"), eq("two files?"), sent.capture(), anyList(), any(),
                anyString());
        assertThat(sent.getValue()).singleElement().satisfies(file -> {
            assertThat(file.filename()).isEqualTo("attachment");
            assertThat(file.contentType()).isNull();
        });
    }

    @Test
    void startingAConversationCarriesTheFiles() throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/conversations");
        request.file(json(Map.of("to", List.of("cy@acme.com"), "subject", "Menu", "body", "")))
                .file(new MockMultipartFile("files", "a.pdf", "application/pdf", PDF))
                .file(new MockMultipartFile("files", "b.txt", "text/plain", "hi".getBytes(StandardCharsets.UTF_8)))
                .header("Authorization", "Bearer " + token);
        mockMvc.perform(request).andExpect(status().isCreated()).andExpect(jsonPath("$.key").isString());

        ArgumentCaptor<List<OutgoingAttachment>> sent = filesCaptor();
        verify(replyService).sendNewEmail(eq("Menu"), eq(""), sent.capture(), eq(List.of("cy@acme.com")), any(),
                anyString());
        assertThat(sent.getValue()).extracting(OutgoingAttachment::filename).containsExactly("a.pdf", "b.txt");
    }

    @Test
    void moreThanTenFilesAreRejectedBeforeSending() throws Exception {
        MockMultipartFile[] files = new MockMultipartFile[11];
        for (int i = 0; i < files.length; i++) {
            files[i] = new MockMultipartFile("files", "f" + i + ".txt", "text/plain", new byte[] {(byte) i});
        }
        sendFiles(bobKey, Map.of("body", "lots"), files)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"))
                .andExpect(jsonPath("$.error.message").value("Attach at most 10 files."));
        verifyNoInteractions(replyService);
    }

    @Test
    void aMultipartRequestWithoutItsMessagePartIsInvalid() throws Exception {
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(new MockMultipartFile("files", "menu.pdf", "application/pdf", PDF))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        verifyNoInteractions(replyService);
    }

    @Test
    void theFilesArePartOfTheIdempotencyFingerprint() throws Exception {
        MockMultipartFile menu = new MockMultipartFile("files", "menu.pdf", "application/pdf", PDF);
        String first = sendFilesWithKey("k-files", Map.of("body", "Menu"), menu)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String replay = sendFilesWithKey("k-files", Map.of("body", "Menu"), menu)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(replay)).isEqualTo(objectMapper.readTree(first));

        sendFilesWithKey("k-files", Map.of("body", "Menu"),
                new MockMultipartFile("files", "menu.pdf", "application/pdf", "other".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("idempotency_key_reused"));
        verify(replyService, times(1)).sendNewEmail(anyString(), anyString(), anyList(), anyList(), any(),
                anyString());
    }

    @Test
    void aMultipartSendWithoutFilesReplaysTheSameJsonSend() throws Exception {
        String first = mockMvc.perform(post("/api/v1/conversations/" + bobKey + "/messages")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "k-same")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("body", "hi"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode replay = objectMapper.readTree(sendFilesWithKey("k-same", Map.of("body", "hi"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        assertThat(replay).isEqualTo(objectMapper.readTree(first));
    }

    private ResultActions sendFiles(String key, Map<String, Object> message, MockMultipartFile... files)
            throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/conversations/" + key + "/messages");
        request.file(json(message));
        for (MockMultipartFile file : files) {
            request.file(file);
        }
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private ResultActions sendFilesWithKey(String idempotencyKey, Map<String, Object> message,
                                           MockMultipartFile... files) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/conversations/" + bobKey + "/messages");
        request.file(json(message));
        for (MockMultipartFile file : files) {
            request.file(file);
        }
        return mockMvc.perform(request.header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", idempotencyKey));
    }

    private MockMultipartFile json(Object message) throws Exception {
        return new MockMultipartFile("message", "", MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsBytes(message));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentCaptor<List<OutgoingAttachment>> filesCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    }
}

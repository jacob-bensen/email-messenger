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
import org.springframework.mock.web.MockPart;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** docs/API.md §5.8.2. SMTP is mocked at {@link ReplyService}; recording and storage are real. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiSendAttachmentsIntegrationTest {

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

        EmailThread lunch = threads.save(new EmailThread(owner, "Lunch", "<Lunch@x>"));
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
    @SuppressWarnings("unchecked")
    void aReplyCarriesItsFilesAndTheBubbleListsThemAsDownloadable() throws Exception {
        sendMultipart("/api/v1/conversations/" + bobKey + "/messages", null,
                Map.of("body", "Menu attached", "asReply", true),
                file("C:\\Users\\ada\\menu.pdf", "application/pdf", "%PDF-menu"),
                file("photo.jpg", "image/jpeg", "jpeg-bytes"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(bobKey));

        ArgumentCaptor<List<OutgoingAttachment>> sent = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendReply(any(ReplyService.Threading.class), eq("Menu attached"), sent.capture(),
                eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString());
        assertThat(sent.getValue()).extracting(OutgoingAttachment::filename, OutgoingAttachment::contentType)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("menu.pdf", "application/pdf"),
                        org.assertj.core.groups.Tuple.tuple("photo.jpg", "image/jpeg"));

        em.flush();
        em.clear();
        String detail = mockMvc.perform(get("/api/v1/conversations/" + bobKey)
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.runs[1].outbound").value(true))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments.length()").value(2))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].filename").value("menu.pdf"))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].downloadable").value(true))
                .andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(detail).at("/runs/1/messages/0/attachments/0/id").asLong();
        mockMvc.perform(get("/api/v1/attachments/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(content().bytes("%PDF-menu".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void filesAloneAreEnoughButNothingAtAllIsNot() throws Exception {
        sendMultipart("/api/v1/conversations/" + bobKey + "/messages", null,
                Map.of("body", "", "asReply", true), file("notes.txt", "text/plain", "hello"))
                .andExpect(status().isCreated());

        sendMultipart("/api/v1/conversations/" + bobKey + "/messages", null,
                Map.of("body", "  ", "asReply", true), file("empty.txt", "text/plain", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        verify(replyService, times(1)).sendReply(any(), anyString(), anyList(), anyList(), any(), anyString());
    }

    @Test
    void moreThanTenFilesIsRejectedWithoutSending() throws Exception {
        MockMultipartFile[] files = new MockMultipartFile[11];
        for (int i = 0; i < files.length; i++) {
            files[i] = file("f" + i + ".txt", "text/plain", "x");
        }
        sendMultipart("/api/v1/conversations/" + bobKey + "/messages", null, Map.of("body", "hi"), files)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value("Attach at most 10 files."));
        verifyNoInteractions(replyService);
    }

    @Test
    void aMissingOrMalformedMessagePartIsValidationFailed() throws Exception {
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(file("a.txt", "text/plain", "x"))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        MockPart broken = new MockPart("message", "not json".getBytes(StandardCharsets.UTF_8));
        broken.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages").part(broken)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        verifyNoInteractions(replyService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void startingAConversationWithAFile() throws Exception {
        String expected = keyService.keyFor(List.of("cy@acme.com"), ownerAddressService.addressesFor(owner));
        sendMultipart("/api/v1/conversations", null,
                Map.of("to", List.of("cy@acme.com"), "subject", "Plans", "body", "See attached"),
                file("plan.txt", "text/plain", "step 1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(expected));
        ArgumentCaptor<List<OutgoingAttachment>> sent = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendNewEmail(eq("Plans"), eq("See attached"), sent.capture(),
                eq(List.of("cy@acme.com")), eq("ada@example.com"), anyString());
        assertThat(sent.getValue()).singleElement().satisfies(f -> {
            assertThat(f.filename()).isEqualTo("plan.txt");
            assertThat(f.content()).isEqualTo(bytes("step 1"));
        });
    }

    @Test
    void theIdempotencyFingerprintCoversTheFiles() throws Exception {
        String path = "/api/v1/conversations/" + bobKey + "/messages";
        String first = sendMultipart(path, "files-1", Map.of("body", "Menu"), file("menu.pdf", "application/pdf", "v1"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        sendMultipart(path, "files-1", Map.of("body", "Menu"), file("menu.pdf", "application/pdf", "v1"))
                .andExpect(status().isCreated())
                .andExpect(content().json(first, true));
        sendMultipart(path, "files-1", Map.of("body", "Menu"), file("menu.pdf", "application/pdf", "v2"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("idempotency_key_reused"));
        verify(replyService, times(1)).sendNewEmail(anyString(), anyString(), anyList(), anyList(), any(),
                anyString());
    }

    private ResultActions sendMultipart(String path, String idempotencyKey, Map<String, Object> message,
                                        MockMultipartFile... files) throws Exception {
        MockPart part = new MockPart("message", objectMapper.writeValueAsBytes(message));
        part.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        MockMultipartHttpServletRequestBuilder request = multipart(path);
        for (MockMultipartFile f : files) {
            request.file(f);
        }
        request.part(part).header("Authorization", "Bearer " + token);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mockMvc.perform(request);
    }

    private static MockMultipartFile file(String name, String type, String content) {
        return new MockMultipartFile("attachments", name, type, bytes(content));
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}

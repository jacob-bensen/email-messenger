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
import com.emailmessenger.service.ConversationKeyService;
import com.emailmessenger.service.OutgoingAttachment;
import com.emailmessenger.service.ReplyService;
import com.emailmessenger.web.ConversationChangedEvent;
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
import org.springframework.mail.MailSendException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** docs/API.md §5.26. SMTP is mocked at {@link ReplyService}; recording is real. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@RecordApplicationEvents
class ApiResendIntegrationTest {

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
    @Autowired ApplicationEvents events;

    private User owner;
    private Participant me;
    private Participant bob;
    private String token;
    private String bobKey;
    private EmailThread lunch;

    @BeforeEach
    void setUp() throws Exception {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        me = participants.save(new Participant("ada@example.com", "Ada Lovelace"));
        bob = participants.save(new Participant("bob@acme.com", "Bob Builder"));
        String json = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ApiDtos.LoginRequest("ada@example.com", "correct-horse", null))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        token = objectMapper.readTree(json).get("token").asText();
        lunch = threads.save(new EmailThread(owner, "Lunch", "<Lunch@x>"));
        Message pizza = new Message(lunch, bob, "Lunch", "Pizza at noon?", null,
                LocalDateTime.of(2026, 11, 16, 9, 30));
        pizza.setMessageIdHeader("<Lunch@x>");
        pizza.addRecipient(me, RecipientType.TO);
        lunch.addMessage(messages.save(pizza), true);
        lunch.setConversationKey(keyService.compute(lunch, ownerAddressService.addressesFor(owner)));
        threads.saveAndFlush(lunch);
        bobKey = lunch.getConversationKey();
        em.flush();
        em.clear();
    }

    @Test
    void aBouncedReplyGoesOutAgainWithItsFilesAndReplacesTheFailedCopy() throws Exception {
        long failed = sentReply("Here's the menu", new MockMultipartFile("attachments", "menu.pdf",
                "application/pdf", "pdf-bytes".getBytes()));
        bounce(failed);

        String json = resend(bobKey, failed)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(bobKey))
                .andExpect(jsonPath("$.threadId").value(lunch.getId()))
                .andReturn().getResponse().getContentAsString();
        long copy = objectMapper.readTree(json).get("messageId").asLong();
        assertThat(copy).isNotEqualTo(failed);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> files = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendAgain(eq("Re: Lunch"), eq("Here's the menu"), files.capture(),
                eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString(), eq("<Lunch@x>"));
        assertThat(files.getValue()).singleElement().satisfies(f -> {
            assertThat(f.filename()).isEqualTo("menu.pdf");
            assertThat(f.contentType()).isEqualTo("application/pdf");
            assertThat(new String(f.content())).isEqualTo("pdf-bytes");
        });
        assertThat(events.stream(ConversationChangedEvent.class)).last().isEqualTo(new ConversationChangedEvent(
                owner.getId(), ConversationChangedEvent.Kind.SENT, List.of(bobKey)));

        em.flush();
        em.clear();
        assertThat(messages.findById(failed)).isEmpty();
        String detail = mockMvc.perform(get("/api/v1/conversations/" + bobKey).header("Authorization", bearer()))
                .andExpect(jsonPath("$.messageCount").value(2))
                .andExpect(jsonPath("$.runs[1].messages[0].id").value(copy))
                .andExpect(jsonPath("$.runs[1].messages[0].delivery").value("sent"))
                .andExpect(jsonPath("$.runs[1].messages[0].deliveryError").doesNotExist())
                .andExpect(jsonPath("$.runs[1].messages[0].replyToId").isNumber())
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].downloadable").value(true))
                .andReturn().getResponse().getContentAsString();
        long attachmentId = objectMapper.readTree(detail).at("/runs/1/messages/0/attachments/0/id").asLong();
        mockMvc.perform(get("/api/v1/attachments/" + attachmentId).header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(content().bytes("pdf-bytes".getBytes()));
    }

    @Test
    void aBouncedNewEmailGoesOutAgainUnderItsOwnSubjectInTheSameConversation() throws Exception {
        String json = authed(post("/api/v1/conversations/" + bobKey + "/messages"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("body", "Dinner?", "subject", "Plans")))
                .andExpectCreated();
        long failed = objectMapper.readTree(json).get("messageId").asLong();
        long thread = objectMapper.readTree(json).get("threadId").asLong();
        bounce(failed);

        resend(bobKey, failed)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(bobKey))
                .andExpect(jsonPath("$.threadId").value(thread));

        verify(replyService).sendAgain(eq("Plans"), eq("Dinner?"), eq(List.of()),
                eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString(), isNull());
        em.flush();
        em.clear();
        Message copy = messages.findByThreadIdOrderBySentAtAsc(thread).get(0);
        assertThat(messages.findByThreadIdOrderBySentAtAsc(thread)).hasSize(1);
        assertThat(copy.getId()).isNotEqualTo(failed);
        assertThat(copy.getRecipients()).extracting(r -> r.getParticipant().getEmail())
                .containsExactly("bob@acme.com");
        assertThat(threads.findById(thread).orElseThrow().getConversationKey()).isEqualTo(bobKey);
    }

    @Test
    void onlyYourFailedMessagesCanBeSentAgain() throws Exception {
        long delivered = sentReply("On my way");
        long inbound = messages.findByThreadIdOrderBySentAtAsc(lunch.getId()).get(0).getId();

        resend(bobKey, delivered)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("not_failed"));
        resend(bobKey, inbound)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("not_failed"));
        verify(replyService, times(0)).sendAgain(any(), any(), anyList(), anyList(), any(), any(), any());
    }

    @Test
    void aMessageOutsideTheConversationOrAnUnknownOneIsNotFound() throws Exception {
        long failed = sentReply("On my way");
        bounce(failed);

        resend("0123456789abcdef0123456789abcdef", failed).andExpect(status().isNotFound());
        resend(bobKey, 999_999).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        authed(post("/api/v1/conversations/" + bobKey + "/messages/abc/resend")).perform()
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/conversations/" + bobKey + "/messages/" + failed + "/resend"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aFileWithoutAStoredCopyCannotBeSentAgain() throws Exception {
        long failed = sentReply("Big file attached");
        Message message = messages.findById(failed).orElseThrow();
        message.addAttachment(new Attachment(message, "video.mov", "video/quicktime", 50_000_000L, null));
        messages.saveAndFlush(message);
        bounce(failed);

        resend(bobKey, failed)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("attachments_unavailable"));
        verify(replyService, times(0)).sendAgain(any(), any(), anyList(), anyList(), any(), any(), any());
    }

    @Test
    void aMailServerFailureKeepsTheFailedMessage() throws Exception {
        long failed = sentReply("On my way");
        bounce(failed);
        doThrow(new MailSendException("relay down")).when(replyService)
                .sendAgain(any(), any(), anyList(), anyList(), any(), any(), any());

        resend(bobKey, failed)
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("send_failed"));
        em.flush();
        em.clear();
        assertThat(messages.findById(failed)).get().satisfies(m -> assertThat(m.isDeliveryFailed()).isTrue());
    }

    @Test
    void aRepeatIsNotFoundWithoutAKeyAndAReplayWithOne() throws Exception {
        long first = sentReply("One");
        long second = sentReply("Two");
        bounce(first);
        bounce(second);

        resend(bobKey, first).andExpect(status().isCreated());
        resend(bobKey, first).andExpect(status().isNotFound());

        String once = authed(post("/api/v1/conversations/" + bobKey + "/messages/" + second + "/resend"))
                .header("Idempotency-Key", "k-2").andExpectCreated();
        String again = authed(post("/api/v1/conversations/" + bobKey + "/messages/" + second + "/resend"))
                .header("Idempotency-Key", "k-2").andExpectCreated();
        assertThat(again).isEqualTo(once);
        verify(replyService, times(2)).sendAgain(any(), any(), anyList(), anyList(), any(), any(), any());
    }

    private long sentReply(String body, MockMultipartFile... files) throws Exception {
        var request = multipart("/api/v1/conversations/" + bobKey + "/messages");
        request.file(new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsBytes(Map.of("body", body, "asReply", true))));
        for (MockMultipartFile f : files) {
            request.file(f);
        }
        String json = mockMvc.perform(request.header("Authorization", bearer()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        em.flush();
        em.clear();
        return objectMapper.readTree(json).get("messageId").asLong();
    }

    private void bounce(long messageId) {
        Message message = messages.findById(messageId).orElseThrow();
        message.markDeliveryFailed(LocalDateTime.of(2026, 12, 8, 10, 0), "550 5.1.1 no such user");
        messages.saveAndFlush(message);
        em.clear();
    }

    private ResultActions resend(String key, long messageId) throws Exception {
        return mockMvc.perform(post("/api/v1/conversations/" + key + "/messages/" + messageId + "/resend")
                .header("Authorization", bearer()));
    }

    private String bearer() {
        return "Bearer " + token;
    }

    private Authed authed(MockHttpServletRequestBuilder request) {
        return new Authed(request.header("Authorization", bearer()));
    }

    private final class Authed {
        private final MockHttpServletRequestBuilder request;

        Authed(MockHttpServletRequestBuilder request) {
            this.request = request;
        }

        Authed header(String name, String value) {
            request.header(name, value);
            return this;
        }

        Authed contentType(MediaType type) {
            request.contentType(type);
            return this;
        }

        Authed content(String body) {
            request.content(body);
            return this;
        }

        ResultActions perform() throws Exception {
            return mockMvc.perform(request);
        }

        String andExpectCreated() throws Exception {
            String json = perform().andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            em.flush();
            em.clear();
            return json;
        }
    }
}

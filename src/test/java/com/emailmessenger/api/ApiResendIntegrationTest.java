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
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** docs/API.md §5.26. SMTP is mocked at {@link ReplyService}; recording is real. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@RecordApplicationEvents
class ApiResendIntegrationTest {

    private static final LocalDateTime BOUNCED_AT = LocalDateTime.of(2026, 12, 8, 9, 0);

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
        lunch = inbound("Lunch", bob, List.of(me), "Pizza at noon?", LocalDateTime.of(2026, 11, 16, 9, 30));
        bobKey = lunch.getConversationKey();
    }

    @Test
    void aFailedReplyGoesOutAgainOnItsThreadAndIsSentInPlace() throws Exception {
        long id = sendJson(Map.of("body", "On my way", "asReply", true));
        String oldHeader = messages.findById(id).orElseThrow().getMessageIdHeader();
        fail(id);
        clearInvocations(replyService);
        long count = messages.count();

        resend(bobKey, id)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(bobKey))
                .andExpect(jsonPath("$.threadId").value(lunch.getId()))
                .andExpect(jsonPath("$.messageId").value(id));

        ArgumentCaptor<String> newHeader = ArgumentCaptor.forClass(String.class);
        verify(replyService).resendReply(eq("Re: Lunch"), eq("On my way"), eq(List.of()),
                eq(List.of("bob@acme.com")), eq("ada@example.com"), newHeader.capture(), eq("<Lunch@x>"));
        assertThat(newHeader.getValue()).isNotEqualTo(oldHeader);
        assertThat(messages.count()).isEqualTo(count);
        assertThat(events.stream(ConversationChangedEvent.class)).last().isEqualTo(new ConversationChangedEvent(
                owner.getId(), ConversationChangedEvent.Kind.SENT, List.of(bobKey)));
        em.flush();
        em.clear();
        Message resent = messages.findById(id).orElseThrow();
        assertThat(resent.getMessageIdHeader()).isEqualTo(newHeader.getValue());
        assertThat(resent.getSentAt()).isAfter(BOUNCED_AT);
        conversation()
                .andExpect(jsonPath("$.runs[1].messages[0].id").value(id))
                .andExpect(jsonPath("$.runs[1].messages[0].delivery").value("sent"))
                .andExpect(jsonPath("$.runs[1].messages[0].deliveryError").isEmpty());
    }

    @Test
    void aFailedNewEmailGoesOutAgainAsANewEmail() throws Exception {
        long id = sendJson(Map.of("body", "Separate topic", "subject", "Plans"));
        fail(id);
        clearInvocations(replyService);

        resend(bobKey, id).andExpect(status().isCreated());

        verify(replyService).sendNewEmail(eq("Plans"), eq("Separate topic"), eq(List.of()),
                eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString());
    }

    @Test
    void storedAttachmentsGoOutAgain() throws Exception {
        String json = mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE,
                                objectMapper.writeValueAsBytes(Map.of("body", "Photo", "asReply", true))))
                        .file(new MockMultipartFile("attachments", "photo.jpg", "image/jpeg", "jpeg".getBytes()))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(json).get("messageId").asLong();
        fail(id);
        clearInvocations(replyService);

        resend(bobKey, id).andExpect(status().isCreated());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> files = ArgumentCaptor.forClass(List.class);
        verify(replyService).resendReply(anyString(), eq("Photo"), files.capture(), anyList(), anyString(),
                anyString(), any());
        assertThat(files.getValue()).singleElement().satisfies(f -> {
            assertThat(f.filename()).isEqualTo("photo.jpg");
            assertThat(f.contentType()).isEqualTo("image/jpeg");
            assertThat(new String(f.content())).isEqualTo("jpeg");
        });
    }

    @Test
    void onlyYourOwnFailedMessageCanBeSentAgainAndOnlyOnce() throws Exception {
        long sentOk = sendJson(Map.of("body", "Fine", "asReply", true));
        long inboundId = messages.findByThreadIdOrderBySentAtAsc(lunch.getId()).get(0).getId();
        clearInvocations(replyService);

        resend(bobKey, sentOk).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("not_resendable"));
        resend(bobKey, inboundId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("not_resendable"));
        verifyNoInteractions(replyService);

        fail(sentOk);
        resend(bobKey, sentOk).andExpect(status().isCreated());
        resend(bobKey, sentOk).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("not_resendable"));
    }

    @Test
    void aMessageOutsideTheConversationIsNotFound() throws Exception {
        long id = sendJson(Map.of("body", "Hi", "asReply", true));
        fail(id);
        EmailThread other = inbound("Other", participants.save(new Participant("cy@x.com", "Cy")), List.of(me),
                "Hello", LocalDateTime.of(2026, 11, 16, 9, 0));
        clearInvocations(replyService);

        resend(other.getConversationKey(), id).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        resend("0123456789abcdef0123456789abcdef", id).andExpect(status().isNotFound());
        resend(bobKey, 999_999).andExpect(status().isNotFound());
        verifyNoInteractions(replyService);
    }

    @Test
    void aMailServerRefusalLeavesTheMessageFailedAsBefore() throws Exception {
        long id = sendJson(Map.of("body", "Hello?", "asReply", true));
        fail(id);
        doThrow(new MailSendException("relay down")).when(replyService)
                .resendReply(anyString(), anyString(), anyList(), anyList(), any(), anyString(), any());

        resend(bobKey, id).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("send_failed"));

        em.flush();
        em.clear();
        Message still = messages.findById(id).orElseThrow();
        assertThat(still.getDeliveryFailedAt()).isEqualTo(BOUNCED_AT);
        assertThat(still.getDeliveryError()).isEqualTo("550 5.1.1 no such user");
    }

    @Test
    void resendRequiresABearerToken() throws Exception {
        mockMvc.perform(post("/api/v1/conversations/" + bobKey + "/messages/1/resend"))
                .andExpect(status().isUnauthorized());
    }

    private long sendJson(Map<String, Object> body) throws Exception {
        String json = mockMvc.perform(post("/api/v1/conversations/" + bobKey + "/messages")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("messageId").asLong();
    }

    private void fail(long messageId) {
        em.flush();
        em.clear();
        messages.findById(messageId).orElseThrow().markDeliveryFailed(BOUNCED_AT, "550 5.1.1 no such user");
        em.flush();
        em.clear();
    }

    private ResultActions resend(String key, long messageId) throws Exception {
        return mockMvc.perform(post("/api/v1/conversations/" + key + "/messages/" + messageId + "/resend")
                .header("Authorization", "Bearer " + token));
    }

    private ResultActions conversation() throws Exception {
        return mockMvc.perform(get("/api/v1/conversations/" + bobKey).header("Authorization", "Bearer " + token));
    }

    private EmailThread inbound(String subject, Participant sender, List<Participant> to, String body,
                                LocalDateTime at) {
        EmailThread thread = threads.save(new EmailThread(owner, subject, "<" + subject + "@x>"));
        Message m = new Message(thread, sender, subject, body, null, at);
        m.setMessageIdHeader("<" + subject + "@x>");
        for (Participant p : to) {
            m.addRecipient(p, RecipientType.TO);
        }
        thread.addMessage(messages.save(m), true);
        thread.setConversationKey(keyService.compute(thread, ownerAddressService.addressesFor(owner)));
        threads.saveAndFlush(thread);
        em.flush();
        em.clear();
        return thread;
    }
}

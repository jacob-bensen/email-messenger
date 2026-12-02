package com.emailmessenger.api;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.ApiSendRequest;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.MailAccount;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.repository.ApiSendRequestRepository;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MailAccountRepository;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mail.MailSendException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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

/** docs/API.md §5.8–5.9. SMTP is mocked at {@link ReplyService}; recording is real. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@RecordApplicationEvents
class ApiSendIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired ConversationKeyService keyService;
    @Autowired OwnerAddressService ownerAddressService;
    @Autowired EmailThreadRepository threads;
    @Autowired MessageRepository messages;
    @Autowired ParticipantRepository participants;
    @Autowired MailAccountRepository mailAccounts;
    @Autowired ApiSendRequestRepository sendRequests;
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
    void replyContinuesTheLatestThreadAndRecordsAnOutboundBubble() throws Exception {
        long before = messages.count();

        send(bobKey, Map.of("body", "On my way", "asReply", true))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(bobKey))
                .andExpect(jsonPath("$.threadId").value(lunch.getId()))
                .andExpect(jsonPath("$.messageId").isNumber());

        verify(replyService).sendReply(eq(new ReplyService.Threading(lunch.getId(), "Lunch",
                        "<Lunch@x>", "<Lunch@x>")), eq("On my way"),
                eq(List.of()), eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString());
        assertThat(events.stream(ConversationChangedEvent.class))
                .containsExactly(new ConversationChangedEvent(
                        owner.getId(), ConversationChangedEvent.Kind.SENT, List.of(bobKey)));
        assertThat(messages.count()).isEqualTo(before + 1);
        em.flush();
        em.clear();
        mockMvc.perform(get("/api/v1/conversations/" + bobKey).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.messageCount").value(2))
                .andExpect(jsonPath("$.runs[1].outbound").value(true))
                .andExpect(jsonPath("$.runs[1].messages[0].bodyText").value("On my way"));
    }

    @Test
    void replyToMessageIdAnswersThatMessageOnItsOwnThread() throws Exception {
        long pizza = messages.findByThreadIdOrderBySentAtAsc(lunch.getId()).get(0).getId();
        EmailThread dinner = inbound("Dinner", bob, List.of(me), "Tacos tonight?",
                LocalDateTime.of(2026, 11, 17, 18, 0));
        assertThat(dinner.getConversationKey()).isEqualTo(bobKey);

        String json = send(bobKey, Map.of("body", "Pizza it is", "replyToMessageId", pizza,
                        "asReply", false, "subject", "ignored"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.threadId").value(lunch.getId()))
                .andReturn().getResponse().getContentAsString();

        // The older Lunch thread, not the latest (Dinner) one.
        verify(replyService).sendReply(eq(new ReplyService.Threading(lunch.getId(), "Lunch",
                        "<Lunch@x>", "<Lunch@x>")), eq("Pizza it is"),
                eq(List.of()), eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString());
        long sent = objectMapper.readTree(json).get("messageId").asLong();
        em.flush();
        em.clear();
        mockMvc.perform(get("/api/v1/conversations/" + bobKey).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.runs[2].messages[0].id").value(sent))
                .andExpect(jsonPath("$.runs[2].messages[0].replyToId").value(pizza));
    }

    @Test
    void aReplyCanAnswerYourOwnSentMessageByItsMessageId() throws Exception {
        long first = objectMapper.readTree(send(bobKey, Map.of("body", "New topic", "subject", "Plans"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("messageId").asLong();
        ArgumentCaptor<String> sentId = ArgumentCaptor.forClass(String.class);
        verify(replyService).sendNewEmail(eq("Plans"), eq("New topic"), anyList(), anyList(), any(),
                sentId.capture());
        em.flush();
        em.clear();
        // The recorded copy carries the Message-ID that went out, so the
        // Sent-folder import de-duplicates it and replies can thread onto it.
        assertThat(messages.findById(first).orElseThrow().getMessageIdHeader()).isEqualTo(sentId.getValue());

        send(bobKey, Map.of("body", "Also, bring snacks", "replyToMessageId", first))
                .andExpect(status().isCreated());

        ArgumentCaptor<ReplyService.Threading> threading = ArgumentCaptor.forClass(ReplyService.Threading.class);
        verify(replyService).sendReply(threading.capture(), eq("Also, bring snacks"), anyList(), anyList(),
                any(), anyString());
        assertThat(threading.getValue().threadSubject()).isEqualTo("Plans");
        assertThat(threading.getValue().inReplyTo()).isEqualTo(sentId.getValue());
    }

    @Test
    void replyToAMessageOutsideTheConversationIsNotFound() throws Exception {
        Participant cy = participants.save(new Participant("cy@acme.com", "Cy"));
        EmailThread other = inbound("Elsewhere", cy, List.of(me), "Different person",
                LocalDateTime.of(2026, 11, 17, 8, 0));
        long foreign = messages.findByThreadIdOrderBySentAtAsc(other.getId()).get(0).getId();

        send(bobKey, Map.of("body", "hi", "replyToMessageId", foreign))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        send(bobKey, Map.of("body", "hi", "replyToMessageId", 987654321L))
                .andExpect(status().isNotFound());
        verifyNoInteractions(replyService);
    }

    @Test
    void notAReplySendsANewEmailFiledUnderTheSameConversation() throws Exception {
        String json = send(bobKey, Map.of("body", "Separate topic"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(bobKey))
                .andReturn().getResponse().getContentAsString();

        verify(replyService).sendNewEmail(eq("(no subject)"), eq("Separate topic"), eq(List.of()),
                eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString());
        long threadId = objectMapper.readTree(json).get("threadId").asLong();
        assertThat(threadId).isNotEqualTo(lunch.getId());
        em.flush();
        em.clear();
        mockMvc.perform(get("/api/v1/conversations/" + bobKey).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.threadCount").value(2));
    }

    @Test
    void sendsFromTheChosenMailboxWithItsSignature() throws Exception {
        mailAccounts.save(new MailAccount(owner, "imap.example.com", 993, true, "ada@example.com", "cipher"));
        MailAccount work = new MailAccount(owner, "imap.acme.com", 993, true, "work@acme.com", "cipher");
        work.setSignature("Ada\nAcme Corp");
        work = mailAccounts.save(work);
        // Make the conversation visible in the work mailbox's scope.
        Participant workAddress = participants.save(new Participant("work@acme.com", "Work"));
        inbound("Work", bob, List.of(workAddress), "Status?", LocalDateTime.of(2026, 11, 16, 10, 0));

        mockMvc.perform(post("/api/v1/conversations/" + bobKey + "/messages?mailboxId=" + work.getId())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"All good\",\"subject\":\"  Status  \"}"))
                .andExpect(status().isCreated());

        verify(replyService).sendNewEmail(eq("Status"), eq("All good\n\n-- \nAda\nAcme Corp"), eq(List.of()),
                eq(List.of("bob@acme.com")), eq("work@acme.com"), anyString());
    }

    @Test
    void rejectsABlankOrMissingBodyWithoutSending() throws Exception {
        send(bobKey, Map.of("body", "   ")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        send(bobKey, Map.of()).andExpect(status().isBadRequest());
        send(bobKey, Map.of("body", "x".repeat(100_001))).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/conversations/" + bobKey + "/messages")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        verifyNoInteractions(replyService);
    }

    @Test
    void unknownConversationOrForeignMailboxIsNotFound() throws Exception {
        send("0123456789abcdef0123456789abcdef", Map.of("body", "hi"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        mockMvc.perform(post("/api/v1/conversations/" + bobKey + "/messages?mailboxId=999999")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"hi\"}"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(replyService);
    }

    @Test
    void aConversationWithOnlyYouHasNoRecipients() throws Exception {
        EmailThread note = inbound("Note to self", me, List.of(me), "remember milk",
                LocalDateTime.of(2026, 11, 16, 8, 0));

        send(note.getConversationKey(), Map.of("body", "and eggs"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("no_recipients"));
        verifyNoInteractions(replyService);
    }

    @Test
    void aMailServerFailureIsSendFailedAndRecordsNothing() throws Exception {
        doThrow(new MailSendException("relay down")).when(replyService)
                .sendNewEmail(anyString(), anyString(), anyList(), anyList(), any(), anyString());
        long before = messages.count();

        send(bobKey, Map.of("body", "hello?"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("send_failed"));
        assertThat(messages.count()).isEqualTo(before);
        assertThat(events.stream(ConversationChangedEvent.class)).isEmpty();
    }

    @Test
    void startsAConversationKeyedByTheRecipients() throws Exception {
        String expected = keyService.keyFor(List.of("cy@acme.com", "dee@acme.com"),
                ownerAddressService.addressesFor(owner));

        mockMvc.perform(post("/api/v1/conversations").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "to", List.of("cy@acme.com; dee@acme.com", "cy@acme.com", "not-an-address"),
                                "subject", "Kickoff",
                                "body", "Monday at 10?"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(expected));

        verify(replyService).sendNewEmail(eq("Kickoff"), eq("Monday at 10?"), eq(List.of()),
                eq(List.of("cy@acme.com", "dee@acme.com")), eq("ada@example.com"), anyString());
        assertThat(events.stream(ConversationChangedEvent.class))
                .containsExactly(new ConversationChangedEvent(
                        owner.getId(), ConversationChangedEvent.Kind.SENT, List.of(expected)));
        em.flush();
        em.clear();
        mockMvc.perform(get("/api/v1/conversations/" + expected).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.group").value(true))
                .andExpect(jsonPath("$.runs[0].outbound").value(true));
    }

    @Test
    void startingWithoutAValidRecipientIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/conversations").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"to\":[\"nobody\"],\"body\":\"hi\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        mockMvc.perform(post("/api/v1/conversations").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"hi\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(replyService);
    }

    @Test
    void sendingRequiresABearerToken() throws Exception {
        mockMvc.perform(post("/api/v1/conversations/" + bobKey + "/messages")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"hi\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(replyService);
    }

    @Test
    void aRetryWithTheSameIdempotencyKeyReplaysTheFirstResultWithoutSendingAgain() throws Exception {
        long before = messages.count();
        String first = sendWithKey(bobKey, "k-1", Map.of("body", "On my way", "asReply", true))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        sendWithKey(bobKey, "k-1", Map.of("body", "On my way", "asReply", true))
                .andExpect(status().isCreated())
                .andExpect(content().json(first, true));

        verify(replyService, times(1)).sendReply(any(ReplyService.Threading.class), anyString(), anyList(), anyList(), any(), anyString());
        assertThat(messages.count()).isEqualTo(before + 1);
        assertThat(events.stream(ConversationChangedEvent.class)).hasSize(1);
    }

    @Test
    void aDifferentMessageUnderAUsedKeyIsRejected() throws Exception {
        sendWithKey(bobKey, "k-2", Map.of("body", "First")).andExpect(status().isCreated());

        sendWithKey(bobKey, "k-2", Map.of("body", "Second"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("idempotency_key_reused"));
        verify(replyService, times(1)).sendNewEmail(anyString(), anyString(), anyList(), anyList(), any(), anyString());
    }

    @Test
    void keysArePerUserAndPerEndpoint() throws Exception {
        sendWithKey(bobKey, "shared", Map.of("body", "Hi")).andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/conversations").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "shared")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"to\":[\"bob@acme.com\"],\"body\":\"Hi\"}"))
                .andExpect(status().isUnprocessableEntity());

        userService.register("eve@example.com", "correct-horse", "Eve");
        String eve = objectMapper.readTree(mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"eve@example.com\",\"password\":\"correct-horse\"}"))
                .andReturn().getResponse().getContentAsString()).get("token").asText();
        mockMvc.perform(post("/api/v1/conversations").header("Authorization", "Bearer " + eve)
                        .header("Idempotency-Key", "shared")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"to\":[\"bob@acme.com\"],\"body\":\"Hi\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void aFailedSendFreesTheKeyForARetry() throws Exception {
        doThrow(new MailSendException("relay down")).doNothing().when(replyService)
                .sendNewEmail(anyString(), anyString(), anyList(), anyList(), any(), anyString());

        sendWithKey(bobKey, "k-3", Map.of("body", "hello?")).andExpect(status().isBadGateway());
        sendWithKey(bobKey, "k-3", Map.of("body", "hello?")).andExpect(status().isCreated());
        verify(replyService, times(2)).sendNewEmail(anyString(), anyString(), anyList(), anyList(), any(), anyString());
    }

    @Test
    void aClaimWithoutARecordedOutcomeIsInProgress() throws Exception {
        sendRequests.saveAndFlush(new ApiSendRequest(owner.getId(), "k-4",
                ApiSendIdempotency.fingerprint("messages", bobKey, null, "hi", null, false, null),
                LocalDateTime.now()));

        sendWithKey(bobKey, "k-4", Map.of("body", "hi"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("send_in_progress"));
        verifyNoInteractions(replyService);
    }

    @Test
    void anExpiredKeyCanBeUsedAgain() throws Exception {
        sendRequests.saveAndFlush(new ApiSendRequest(owner.getId(), "k-5", "old-fingerprint",
                LocalDateTime.now().minusHours(25)));

        sendWithKey(bobKey, "k-5", Map.of("body", "hi")).andExpect(status().isCreated());
    }

    @Test
    void aMalformedIdempotencyKeyIsRejectedBeforeSending() throws Exception {
        sendWithKey(bobKey, "has space", Map.of("body", "hi"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        sendWithKey(bobKey, "x".repeat(101), Map.of("body", "hi")).andExpect(status().isBadRequest());
        verifyNoInteractions(replyService);
    }

    @Test
    void aMultipartReplyCarriesFilesAndRecordsThemDownloadable() throws Exception {
        byte[] pdf = "%PDF-1.4 menu".getBytes(StandardCharsets.UTF_8);
        String json = mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(messagePart(Map.of("body", "", "asReply", true)))
                        .file(new MockMultipartFile("attachments", "C:\\Users\\ada\\menu.pdf", "application/pdf", pdf))
                        .file(new MockMultipartFile("attachments", "notes.txt", null, "hi".getBytes(StandardCharsets.UTF_8)))
                        .file(new MockMultipartFile("attachments", "empty.bin", "application/octet-stream", new byte[0]))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.threadId").value(lunch.getId()))
                .andReturn().getResponse().getContentAsString();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> files = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendReply(any(ReplyService.Threading.class), eq(""), files.capture(),
                eq(List.of("bob@acme.com")), eq("ada@example.com"), anyString());
        assertThat(files.getValue()).extracting(OutgoingAttachment::filename, OutgoingAttachment::contentType)
                .containsExactly(tuple("menu.pdf", "application/pdf"),
                        tuple("notes.txt", "application/octet-stream"));
        assertThat(files.getValue().get(0).content()).isEqualTo(pdf);

        long messageId = objectMapper.readTree(json).get("messageId").asLong();
        em.flush();
        em.clear();
        String detail = mockMvc.perform(get("/api/v1/conversations/" + bobKey)
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.runs[1].messages[0].id").value(messageId))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].filename").value("menu.pdf"))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].sizeBytes").value(pdf.length))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[0].downloadable").value(true))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments[1].filename").value("notes.txt"))
                .andExpect(jsonPath("$.runs[1].messages[0].attachments.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        long attachmentId = objectMapper.readTree(detail)
                .at("/runs/1/messages/0/attachments/0/id").asLong();
        mockMvc.perform(get("/api/v1/attachments/" + attachmentId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().bytes(pdf));
    }

    @Test
    void aMultipartNewConversationSendsTheFiles() throws Exception {
        mockMvc.perform(multipart("/api/v1/conversations")
                        .file(messagePart(Map.of("to", List.of("cy@acme.com"), "subject", "Deck")))
                        .file(new MockMultipartFile("attachments", "deck.pdf", "application/pdf", new byte[]{1, 2}))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value(keyService.keyFor(List.of("cy@acme.com"),
                        ownerAddressService.addressesFor(owner))));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutgoingAttachment>> files = ArgumentCaptor.forClass(List.class);
        verify(replyService).sendNewEmail(eq("Deck"), eq(""), files.capture(),
                eq(List.of("cy@acme.com")), eq("ada@example.com"), anyString());
        assertThat(files.getValue()).singleElement()
                .satisfies(f -> assertThat(f.filename()).isEqualTo("deck.pdf"))
                .satisfies(f -> assertThat(f.content()).containsExactly(1, 2));
    }

    @Test
    void aMultipartSendWithNoFilesStillNeedsABody() throws Exception {
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(messagePart(Map.of("body", " ")))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        verifyNoInteractions(replyService);
    }

    @Test
    void multipartProblemsAreRejectedBeforeSending() throws Exception {
        // No message part.
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(new MockMultipartFile("attachments", "a.txt", "text/plain", new byte[]{1}))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        // Message part that is not JSON.
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(new MockMultipartFile("message", null, "application/json",
                                "{not json".getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        // Too many files.
        var tooMany = multipart("/api/v1/conversations/" + bobKey + "/messages")
                .file(messagePart(Map.of("body", "files")));
        for (int i = 0; i <= ApiUploads.MAX_FILES; i++) {
            tooMany.file(new MockMultipartFile("attachments", "f" + i + ".txt", "text/plain", new byte[]{1}));
        }
        mockMvc.perform(tooMany.header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        // A file over 10 MB.
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(messagePart(Map.of("body", "big")))
                        .file(new MockMultipartFile("attachments", "big.bin", "application/octet-stream",
                                new byte[(int) ApiUploads.MAX_FILE_BYTES + 1]))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error.code").value("payload_too_large"));
        verifyNoInteractions(replyService);
    }

    @Test
    void theIdempotencyFingerprintCoversTheFiles() throws Exception {
        long before = messages.count();
        String first = mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(messagePart(Map.of("body", "menu", "asReply", true)))
                        .file(new MockMultipartFile("attachments", "menu.pdf", "application/pdf", new byte[]{1}))
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "files-1"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(messagePart(Map.of("body", "menu", "asReply", true)))
                        .file(new MockMultipartFile("attachments", "menu.pdf", "application/pdf", new byte[]{1}))
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "files-1"))
                .andExpect(status().isCreated())
                .andExpect(content().json(first, true));
        mockMvc.perform(multipart("/api/v1/conversations/" + bobKey + "/messages")
                        .file(messagePart(Map.of("body", "menu", "asReply", true)))
                        .file(new MockMultipartFile("attachments", "menu.pdf", "application/pdf", new byte[]{2}))
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "files-1"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("idempotency_key_reused"));
        // The same text as JSON, without the file, is a different request too.
        sendWithKey(bobKey, "files-1", Map.of("body", "menu", "asReply", true))
                .andExpect(status().isUnprocessableEntity());

        verify(replyService, times(1)).sendReply(any(ReplyService.Threading.class), anyString(), anyList(),
                anyList(), any(), anyString());
        assertThat(messages.count()).isEqualTo(before + 1);
    }

    private MockMultipartFile messagePart(Map<String, Object> body) throws Exception {
        return new MockMultipartFile("message", null, MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsBytes(body));
    }

    private ResultActions sendWithKey(String key, String idempotencyKey, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post("/api/v1/conversations/" + key + "/messages")
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions send(String key, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post("/api/v1/conversations/" + key + "/messages")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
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

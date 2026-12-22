package com.emailmessenger.api;

import org.springframework.test.web.servlet.ResultActions;
import com.emailmessenger.domain.ContactsChangedEvent;
import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.MailAccount;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MailAccountRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.service.ConversationKeyService;
import com.emailmessenger.service.ParticipantService;
import com.emailmessenger.service.SignatureSnapshotService;
import com.emailmessenger.web.ConversationChangedEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@RecordApplicationEvents
class ApiConversationIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired ConversationKeyService keyService;
    @Autowired OwnerAddressService ownerAddressService;
    @Autowired EmailThreadRepository threads;
    @Autowired MessageRepository messages;
    @Autowired ParticipantRepository participants;
    @Autowired ParticipantService participantService;
    @Autowired MailAccountRepository mailAccounts;
    @Autowired SignatureSnapshotService signatureSnapshots;
    @PersistenceContext EntityManager em;
    @Autowired ApplicationEvents events;

    private User owner;
    private Participant me;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        me = participants.save(new Participant(owner, "ada@example.com", "Ada Lovelace"));
        String json = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ApiDtos.LoginRequest("ada@example.com", "correct-horse", null))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        token = objectMapper.readTree(json).get("token").asText();
    }

    @Test
    void listsConversationsMostRecentFirstWithCounts() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        Participant cy = participants.save(new Participant(owner, "cy@acme.com", "Cy"));
        inbound("Old", bob, List.of(me), "older message", false, LocalDateTime.of(2026, 1, 1, 9, 0));
        inbound("New", cy, List.of(me), "newest message", true, LocalDateTime.of(2026, 1, 2, 9, 30));

        mockMvc.perform(get("/api/v1/conversations").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].title").value("Cy"))
                .andExpect(jsonPath("$.items[0].initials").value("C"))
                .andExpect(jsonPath("$.items[0].unread").value(true))
                .andExpect(jsonPath("$.items[0].preview").value("newest message"))
                .andExpect(jsonPath("$.items[0].lastActivityAt").value("2026-01-02T09:30:00Z"))
                .andExpect(jsonPath("$.items[0].key").value(
                        keyService.keyFor(List.of("cy@acme.com"), ownerAddressService.addressesFor(owner))))
                .andExpect(jsonPath("$.items[0].group").value(false))
                .andExpect(jsonPath("$.items[0].memberCount").value(1))
                .andExpect(jsonPath("$.items[0].threadCount").value(1))
                .andExpect(jsonPath("$.items[0].senderEmail").value("cy@acme.com"))
                .andExpect(jsonPath("$.items[1].title").value("Bob Builder"))
                .andExpect(jsonPath("$.items[1].initials").value("BB"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(30))
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.counts.all").value(2))
                .andExpect(jsonPath("$.counts.unread").value(1))
                .andExpect(jsonPath("$.counts.awaiting").value(2))
                .andExpect(jsonPath("$.counts.attachments").value(0));
    }

    @Test
    void filtersSearchesAndPages() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob"));
        Participant cy = participants.save(new Participant(owner, "cy@acme.com", "Cy"));
        inbound("Lunch", bob, List.of(me), "pizza?", false, LocalDateTime.of(2026, 1, 1, 9, 0));
        inbound("Report", cy, List.of(me), "numbers", true, LocalDateTime.of(2026, 1, 2, 9, 0));

        mockMvc.perform(get("/api/v1/conversations?filter=UNREAD").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].title").value("Cy"))
                .andExpect(jsonPath("$.counts.all").value(2));

        mockMvc.perform(get("/api/v1/conversations?q=pizza").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].title").value("Bob"));

        mockMvc.perform(get("/api/v1/conversations?size=1&page=0").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.hasNext").value(true));
    }

    @Test
    void scopesToAMailboxOnlyWhenTheUserHasSeveral() throws Exception {
        MailAccount personal = mailAccounts.save(new MailAccount(owner, "imap.example.com", 993, true,
                "ada@example.com", "ciphertext"));
        MailAccount work = mailAccounts.save(new MailAccount(owner, "imap.acme.com", 993, true,
                "work@acme.com", "ciphertext"));
        Participant workAddress = participants.save(new Participant(owner, "work@acme.com", "Work"));
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob"));
        Participant cy = participants.save(new Participant(owner, "cy@acme.com", "Cy"));
        inbound("Work", bob, List.of(workAddress), "work", false, LocalDateTime.of(2026, 1, 1, 9, 0));
        inbound("Home", cy, List.of(me), "home", false, LocalDateTime.of(2026, 1, 2, 9, 0));

        mockMvc.perform(get("/api/v1/conversations?mailboxId=" + work.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].title").value("Bob"))
                .andExpect(jsonPath("$.items[0].accounts", hasSize(0)))
                .andExpect(jsonPath("$.counts.all").value(1));

        mockMvc.perform(get("/api/v1/conversations?mailboxId=" + personal.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items[0].title").value("Cy"));

        mockMvc.perform(get("/api/v1/conversations").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[1].accounts[0]").value("work@acme.com"));
    }

    @Test
    void anotherUsersMailboxIsNotFound() throws Exception {
        User other = userService.register("eve@example.com", "correct-horse", "Eve");
        MailAccount theirs = mailAccounts.save(new MailAccount(other, "imap.example.com", 993, true,
                "eve@example.com", "ciphertext"));

        mockMvc.perform(get("/api/v1/conversations?mailboxId=" + theirs.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
    }

    @Test
    void rejectsBadParameters() throws Exception {
        for (String query : List.of("filter=starred", "size=0", "size=101", "page=-1", "page=abc", "mailboxId=x")) {
            mockMvc.perform(get("/api/v1/conversations?" + query).header("Authorization", "Bearer " + token))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("validation_failed"));
        }
    }

    @Test
    void requiresABearerToken() throws Exception {
        mockMvc.perform(get("/api/v1/conversations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("unauthorized"));
    }

    @Test
    void anEmptyMailboxIsAnEmptyPage() throws Exception {
        mockMvc.perform(get("/api/v1/conversations").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.totalItems").value(0))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void returnsOneConversationAsBubbleRunsWithoutMarkingItRead() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        inbound("Lunch", bob, List.of(me), "Pizza at noon?\n\nOr 1pm", true, LocalDateTime.of(2026, 1, 1, 9, 0));
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));

        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value(key))
                .andExpect(jsonPath("$.title").value("Bob Builder"))
                .andExpect(jsonPath("$.initials").value("BB"))
                .andExpect(jsonPath("$.group").value(false))
                .andExpect(jsonPath("$.threadCount").value(1))
                .andExpect(jsonPath("$.messageCount").value(1))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.members", hasSize(1)))
                .andExpect(jsonPath("$.members[0].email").value("bob@acme.com"))
                .andExpect(jsonPath("$.members[0].label").value("Bob Builder"))
                .andExpect(jsonPath("$.members[0].signature").isEmpty())
                .andExpect(jsonPath("$.runs", hasSize(1)))
                .andExpect(jsonPath("$.runs[0].outbound").value(false))
                .andExpect(jsonPath("$.runs[0].sender.email").value("bob@acme.com"))
                .andExpect(jsonPath("$.runs[0].thread.subject").value("Lunch"))
                .andExpect(jsonPath("$.runs[0].messages[0].sentAt").value("2026-01-01T09:00:00Z"))
                .andExpect(jsonPath("$.runs[0].messages[0].bodyText").value("Pizza at noon?\n\nOr 1pm"))
                .andExpect(jsonPath("$.runs[0].messages[0].replyToId").isEmpty())
                .andExpect(jsonPath("$.runs[0].messages[0].attachments", hasSize(0)));

        mockMvc.perform(get("/api/v1/conversations?filter=unread").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    void pagesTheTimelineNewestFirstWithABeforeCursor() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        EmailThread thread = threads.save(new EmailThread(owner, "Chat", "<chat@x>"));
        List<Long> ids = new java.util.ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            Message m = new Message(thread, bob, "Chat", "m" + i, null, LocalDateTime.of(2026, 1, i, 9, 0));
            m.addRecipient(me, RecipientType.TO);
            Message saved = messages.save(m);
            thread.addMessage(saved, true);
            ids.add(saved.getId());
        }
        thread.setConversationKey(keyService.compute(thread, ownerAddressService.addressesFor(owner)));
        threads.saveAndFlush(thread);
        em.clear();
        String url = "/api/v1/conversations/" + thread.getConversationKey();

        mockMvc.perform(get(url + "?limit=2").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messageCount").value(5))
                .andExpect(jsonPath("$.threadCount").value(1))
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.title").value("Bob Builder"))
                .andExpect(jsonPath("$.runs", hasSize(1)))
                .andExpect(jsonPath("$.runs[0].messages[*].bodyText").value(org.hamcrest.Matchers.contains("m4", "m5")));
        mockMvc.perform(get(url + "?limit=2&before=" + ids.get(3)).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.runs[0].messages[*].bodyText").value(org.hamcrest.Matchers.contains("m2", "m3")));
        mockMvc.perform(get(url + "?limit=5&before=" + ids.get(1)).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.messageCount").value(5))
                .andExpect(jsonPath("$.runs[0].messages[*].bodyText").value(org.hamcrest.Matchers.contains("m1")));
        mockMvc.perform(get(url + "?before=" + ids.get(0)).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.runs", hasSize(0)));
        mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.runs[0].messages", hasSize(5)));
    }

    @Test
    void listsTheConversationsThreadsAndFiltersTheTimelineToOne() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        EmailThread lunch = threads.save(new EmailThread(owner, "Lunch", "<lunch@x>"));
        EmailThread invoice = threads.save(new EmailThread(owner, "Invoice", "<invoice@x>"));
        List<Long> lunchIds = new java.util.ArrayList<>();
        int[][] plan = { {0, 1}, {1, 2}, {0, 3}, {0, 4} };
        for (int[] step : plan) {
            EmailThread t = step[0] == 0 ? lunch : invoice;
            Message m = new Message(t, bob, t.getSubject(), t.getSubject() + step[1], null,
                    LocalDateTime.of(2026, 1, step[1], 9, 0));
            m.addRecipient(me, RecipientType.TO);
            Message saved = messages.save(m);
            t.addMessage(saved, false);
            if (t == lunch) {
                lunchIds.add(saved.getId());
            }
        }
        for (EmailThread t : List.of(lunch, invoice)) {
            t.setConversationKey(keyService.compute(t, ownerAddressService.addressesFor(owner)));
            threads.saveAndFlush(t);
        }
        em.clear();
        String url = "/api/v1/conversations/" + lunch.getConversationKey();

        mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.threadCount").value(2))
                .andExpect(jsonPath("$.threads", hasSize(2)))
                .andExpect(jsonPath("$.threads[0].id").value(lunch.getId()))
                .andExpect(jsonPath("$.threads[0].subject").value("Lunch"))
                .andExpect(jsonPath("$.threads[0].messageCount").value(3))
                .andExpect(jsonPath("$.threads[0].lastSentAt").value("2026-01-04T09:00:00Z"))
                .andExpect(jsonPath("$.threads[1].id").value(invoice.getId()))
                .andExpect(jsonPath("$.threads[1].messageCount").value(1))
                .andExpect(jsonPath("$.runs", hasSize(3)));

        mockMvc.perform(get(url + "?threadId=" + lunch.getId() + "&limit=2").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messageCount").value(4))
                .andExpect(jsonPath("$.threads", hasSize(2)))
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.runs", hasSize(1)))
                .andExpect(jsonPath("$.runs[0].thread.id").value(lunch.getId()))
                .andExpect(jsonPath("$.runs[0].messages[*].bodyText")
                        .value(org.hamcrest.Matchers.contains("Lunch3", "Lunch4")));
        mockMvc.perform(get(url + "?threadId=" + lunch.getId() + "&before=" + lunchIds.get(1))
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.runs[0].messages[*].bodyText")
                        .value(org.hamcrest.Matchers.contains("Lunch1")));
        mockMvc.perform(get(url + "?threadId=" + invoice.getId()).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.runs", hasSize(1)))
                .andExpect(jsonPath("$.runs[0].messages[*].bodyText")
                        .value(org.hamcrest.Matchers.contains("Invoice2")));
    }

    @Test
    void aThreadFilterOutsideTheConversationIsNotFound() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob"));
        Participant cy = participants.save(new Participant(owner, "cy@acme.com", "Cy"));
        inbound("Lunch", bob, List.of(me), "pizza?", true, LocalDateTime.of(2026, 1, 1, 9, 0));
        inbound("Other", cy, List.of(me), "hi", true, LocalDateTime.of(2026, 1, 2, 9, 0));
        EmailThread lunch = threads.findAll().stream().filter(t -> "Lunch".equals(t.getSubject())).findFirst().orElseThrow();
        EmailThread other = threads.findAll().stream().filter(t -> "Other".equals(t.getSubject())).findFirst().orElseThrow();
        String url = "/api/v1/conversations/" + lunch.getConversationKey();

        mockMvc.perform(get(url + "?threadId=" + other.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        mockMvc.perform(get(url + "?threadId=abc").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        Long otherMessage = other.getMessages().get(0).getId();
        mockMvc.perform(get(url + "?threadId=" + lunch.getId() + "&before=" + otherMessage)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsBadPagingParameters() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob"));
        inbound("Lunch", bob, List.of(me), "pizza?", true, LocalDateTime.of(2026, 1, 1, 9, 0));
        String url = "/api/v1/conversations/"
                + keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));

        for (String query : List.of("?limit=0", "?limit=201", "?before=abc", "?limit=x")) {
            mockMvc.perform(get(url + query).header("Authorization", "Bearer " + token))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("validation_failed"));
        }
        mockMvc.perform(get(url + "?before=987654321").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
    }

    @Test
    void eachThreadCountsMailReceivedSinceItWasLastRead() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        EmailThread lunch = threads.save(new EmailThread(owner, "Lunch", "<lunch@x>"));
        EmailThread invoice = threads.save(new EmailThread(owner, "Invoice", "<invoice@x>"));
        addInbound(lunch, bob, 1);
        addInbound(invoice, bob, 2);
        for (EmailThread t : List.of(lunch, invoice)) {
            t.setConversationKey(keyService.compute(t, ownerAddressService.addressesFor(owner)));
            threads.saveAndFlush(t);
        }
        String key = lunch.getConversationKey();
        String url = "/api/v1/conversations/" + key;
        em.clear();

        // Never read: every received message counts.
        mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.threads[0].subject").value("Invoice"))
                .andExpect(jsonPath("$.threads[0].unreadCount").value(1))
                .andExpect(jsonPath("$.threads[1].unreadCount").value(1));
        mockMvc.perform(post(url + "/read").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        EmailThread reloaded = threads.findById(lunch.getId()).orElseThrow();
        addInbound(reloaded, bob, 3);
        addInbound(reloaded, bob, 4);
        threads.saveAndFlush(reloaded);
        em.clear();

        // Reading does not clear it, so the opening response still shows it.
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get(url + "?threadId=" + invoice.getId()).header("Authorization", "Bearer " + token))
                    .andExpect(jsonPath("$.threads[0].subject").value("Lunch"))
                    .andExpect(jsonPath("$.threads[0].unreadCount").value(2))
                    .andExpect(jsonPath("$.threads[1].unreadCount").value(0));
        }
        mockMvc.perform(post(url + "/read").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
        em.flush();
        em.clear();
        mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.threads[0].unreadCount").value(0))
                .andExpect(jsonPath("$.threads[1].unreadCount").value(0));
    }

    @Test
    void markReadWithThreadIdLeavesTheOtherThreadsUnread() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        EmailThread lunch = threads.save(new EmailThread(owner, "Lunch", "<lunch@x>"));
        EmailThread invoice = threads.save(new EmailThread(owner, "Invoice", "<invoice@x>"));
        EmailThread elsewhere = threads.save(new EmailThread(owner, "Elsewhere", "<else@x>"));
        addInbound(lunch, bob, 1);
        addInbound(invoice, bob, 2);
        addInbound(elsewhere, participants.save(new Participant(owner, "cy@acme.com", "Cy")), 3);
        for (EmailThread t : List.of(lunch, invoice, elsewhere)) {
            t.setConversationKey(keyService.compute(t, ownerAddressService.addressesFor(owner)));
            threads.saveAndFlush(t);
        }
        String url = "/api/v1/conversations/" + lunch.getConversationKey();
        em.clear();

        // Another conversation's thread is not one of this one's: nothing is marked.
        mockMvc.perform(post(url + "/read?threadId=" + elsewhere.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        mockMvc.perform(post(url + "/read?threadId=seven").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        assertThat(threads.findById(elsewhere.getId()).orElseThrow().isUnread()).isTrue();
        assertThat(threads.findById(lunch.getId()).orElseThrow().isUnread()).isTrue();

        mockMvc.perform(post(url + "/read?threadId=" + invoice.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
        em.flush();
        em.clear();
        mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.threads[0].subject").value("Invoice"))
                .andExpect(jsonPath("$.threads[0].unreadCount").value(0))
                .andExpect(jsonPath("$.threads[1].unreadCount").value(1));
        mockMvc.perform(get("/api/v1/conversations?q=Lunch").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items[0].unread").value(true));

        mockMvc.perform(post(url + "/read").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
        em.flush();
        em.clear();
        mockMvc.perform(get("/api/v1/conversations?q=Lunch").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items[0].unread").value(false));
        // Each mark-read names only the threads it turned read (§5.24).
        assertThat(events.stream(ConversationChangedEvent.class).map(ConversationChangedEvent::threadIds))
                .containsExactly(List.of(invoice.getId()), List.of(lunch.getId()));
    }

    private void addInbound(EmailThread thread, Participant from, int day) {
        Message m = new Message(thread, from, thread.getSubject(), thread.getSubject() + day, null,
                LocalDateTime.of(2026, 1, day, 9, 0));
        m.addRecipient(me, RecipientType.TO);
        thread.addMessage(messages.save(m));
    }

    @Test
    void markReadClearsUnreadAndIsIdempotent() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob"));
        inbound("Lunch", bob, List.of(me), "pizza?", true, LocalDateTime.of(2026, 1, 1, 9, 0));
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));

        long threadId = threads.findThreadsByConversationKey(owner, key).get(0).getId();

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/conversations/" + key + "/read").header("Authorization", "Bearer " + token))
                    .andExpect(status().isNoContent());
        }
        em.clear();
        mockMvc.perform(get("/api/v1/conversations").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items[0].unread").value(false))
                .andExpect(jsonPath("$.counts.unread").value(0));
        // Only the first call changed anything, so only it is announced (§5.24).
        assertThat(events.stream(ConversationChangedEvent.class))
                .containsExactly(new ConversationChangedEvent(
                        owner.getId(), ConversationChangedEvent.Kind.READ, List.of(key),
                        List.of(threadId)));
    }

    @Test
    void anotherUsersConversationIsNotFound() throws Exception {
        User other = userService.register("eve@example.com", "correct-horse", "Eve");
        Participant eve = participants.save(new Participant(owner, "eve@example.com", "Eve"));
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob"));
        EmailThread thread = threads.save(new EmailThread(other, "Secret", "<secret@x>"));
        Message m = new Message(thread, bob, "Secret", "for eve only", null, LocalDateTime.of(2026, 1, 1, 9, 0));
        m.addRecipient(eve, RecipientType.TO);
        thread.addMessage(messages.save(m), true);
        String key = keyService.compute(thread, ownerAddressService.addressesFor(other));
        thread.setConversationKey(key);
        threads.saveAndFlush(thread);

        for (var request : List.of(get("/api/v1/conversations/" + key),
                post("/api/v1/conversations/" + key + "/read"),
                get("/api/v1/conversations/not-a-key"))) {
            mockMvc.perform(request.header("Authorization", "Bearer " + token))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("not_found"));
        }
        em.clear();
        org.assertj.core.api.Assertions.assertThat(threads.findById(thread.getId()).orElseThrow().isUnread()).isTrue();
    }

    @Test
    void conversationScopesToAMailbox() throws Exception {
        mailAccounts.save(new MailAccount(owner, "imap.example.com", 993, true, "ada@example.com", "ciphertext"));
        MailAccount work = mailAccounts.save(new MailAccount(owner, "imap.acme.com", 993, true,
                "work@acme.com", "ciphertext"));
        Participant workAddress = participants.save(new Participant(owner, "work@acme.com", "Work"));
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob"));
        inbound("Home", bob, List.of(me), "home", true, LocalDateTime.of(2026, 1, 1, 9, 0));
        inbound("Work", bob, List.of(workAddress), "work", true, LocalDateTime.of(2026, 1, 2, 9, 0));
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));

        mockMvc.perform(get("/api/v1/conversations/" + key + "?mailboxId=" + work.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.threadCount").value(1))
                .andExpect(jsonPath("$.runs[0].messages[0].bodyText").value("work"));
        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.threadCount").value(2));

        mockMvc.perform(post("/api/v1/conversations/" + key + "/read?mailboxId=" + work.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
        em.clear();
        mockMvc.perform(get("/api/v1/conversations?filter=unread").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.counts.unread").value(1));
    }

    @Test
    void membersCarryTheirLatestSignatureAsAContactCard() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        inbound("Quote", bob, List.of(me),
                "Here it is.\n-- \nBob Builder\nHead of Sales, Acme Ltd\nM: +1 555 010 0199\nwww.acme.example",
                true, LocalDateTime.of(2026, 1, 1, 9, 0));
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));

        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[0].signature.text")
                        .value("Bob Builder\nHead of Sales, Acme Ltd\nM: +1 555 010 0199\nwww.acme.example"))
                .andExpect(jsonPath("$.members[0].signature.title").value("Head of Sales"))
                .andExpect(jsonPath("$.members[0].signature.company").value("Acme Ltd"))
                .andExpect(jsonPath("$.members[0].signature.phones", hasSize(1)))
                .andExpect(jsonPath("$.members[0].signature.phones[0].label").value("Mobile"))
                .andExpect(jsonPath("$.members[0].signature.phones[0].number").value("+1 555 010 0199"))
                .andExpect(jsonPath("$.members[0].signature.phones[0].tel").value("+15550100199"))
                .andExpect(jsonPath("$.members[0].signature.sites[0]").value("https://www.acme.example"))
                .andExpect(jsonPath("$.runs[0].messages[0].bodyText").value("Here it is."));
    }

    @Test
    void aMessageWhoseSignatureReplacedAPhoneNumberCarriesTheChangeAcrossPages() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        inbound("Quote", bob, List.of(me),
                "Here it is.\n-- \nBob Builder\nHead of Sales, Acme Ltd\nM: +1 555 010 0199",
                true, LocalDateTime.of(2026, 1, 1, 9, 0));
        inbound("Update", bob, List.of(me),
                "New number.\n-- \nBob Builder\nHead of Sales, Acme Ltd\nM: +1 555 010 0200",
                true, LocalDateTime.of(2026, 1, 2, 9, 0));
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));

        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runs[0].messages[0].signatureChanges", hasSize(0)))
                .andExpect(jsonPath("$.runs[1].messages[0].signatureChanges", hasSize(1)))
                .andExpect(jsonPath("$.runs[1].messages[0].signatureChanges[0].field").value("phone"))
                .andExpect(jsonPath("$.runs[1].messages[0].signatureChanges[0].before").value("+1 555 010 0199"))
                .andExpect(jsonPath("$.runs[1].messages[0].signatureChanges[0].after").value("+1 555 010 0200"));
        mockMvc.perform(get("/api/v1/conversations/" + key + "?limit=1").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.runs[0].messages[0].signatureChanges[0].after").value("+1 555 010 0200"));
    }

    @Test
    void storedSignaturesFromAnotherConversationGiveChangesAndPastDetails() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        Participant carol = participants.save(new Participant(owner, "carol@acme.com", "Carol"));
        inbound("Team", bob, List.of(me, carol),
                "All hands.\n-- \nBob Builder\nSales Lead, Acme Ltd\nM: +1 555 010 0199",
                true, LocalDateTime.of(2026, 1, 1, 9, 0));
        inbound("Quote", bob, List.of(me),
                "Here it is.\n-- \nBob Builder\nHead of Sales, Acme Ltd\nM: +1 555 010 0200",
                true, LocalDateTime.of(2026, 1, 2, 9, 0));
        assertThat(signatureSnapshots.backfillBatch(100)).isEqualTo(2);
        assertThat(signatureSnapshots.backfillBatch(100)).isZero();
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));

        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runs[0].messages[0].signatureChanges", hasSize(2)))
                .andExpect(jsonPath("$.runs[0].messages[0].signatureChanges[0].field").value("title"))
                .andExpect(jsonPath("$.runs[0].messages[0].signatureChanges[0].before").value("Sales Lead"))
                .andExpect(jsonPath("$.runs[0].messages[0].signatureChanges[1].before").value("+1 555 010 0199"))
                .andExpect(jsonPath("$.members[0].pastDetails", hasSize(2)))
                .andExpect(jsonPath("$.members[0].pastDetails[0].field").value("title"))
                .andExpect(jsonPath("$.members[0].pastDetails[0].value").value("Sales Lead"))
                .andExpect(jsonPath("$.members[0].pastDetails[0].replacedAt").value("2026-01-02T09:00:00Z"))
                .andExpect(jsonPath("$.members[0].pastDetails[1].value").value("+1 555 010 0199"));
        String group = keyService.keyFor(List.of("bob@acme.com", "carol@acme.com"),
                ownerAddressService.addressesFor(owner));
        mockMvc.perform(get("/api/v1/conversations/" + group).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.runs[0].messages[0].signatureChanges", hasSize(0)))
                .andExpect(jsonPath("$.members[1].pastDetails", hasSize(0)));
    }

    @Test
    void memberCardFallsBackToTheNewestStoredCardFromOtherConversations() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        Participant carol = participants.save(new Participant(owner, "carol@acme.com", "Carol"));
        inbound("Quote", bob, List.of(me),
                "Here it is.\n-- \nBob Builder\nHead of Sales, Acme Ltd\nM: +1 555 010 0199",
                true, LocalDateTime.of(2026, 1, 1, 9, 0));
        inbound("Team", bob, List.of(me, carol), "Thanks all.", true, LocalDateTime.of(2026, 1, 2, 9, 0));
        signatureSnapshots.backfillBatch(100);
        String direct = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));
        String group = keyService.keyFor(List.of("bob@acme.com", "carol@acme.com"),
                ownerAddressService.addressesFor(owner));

        mockMvc.perform(get("/api/v1/conversations/" + group).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[0].email").value("bob@acme.com"))
                .andExpect(jsonPath("$.members[0].signature.title").value("Head of Sales"))
                .andExpect(jsonPath("$.members[0].signature.phones[0].tel").value("+15550100199"))
                .andExpect(jsonPath("$.members[0].signature.sentAt").value("2026-01-01T09:00:00Z"))
                .andExpect(jsonPath("$.members[0].signature.fromOtherConversation").value(true))
                .andExpect(jsonPath("$.members[1].signature").isEmpty());
        mockMvc.perform(get("/api/v1/conversations/" + direct).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.members[0].signature.fromOtherConversation").value(false));

        inbound("Desks", bob, List.of(me, carol),
                "New desk.\n-- \nBob Builder\nHead of Sales, Acme Ltd\nM: +1 555 010 0200",
                true, LocalDateTime.of(2026, 1, 3, 9, 0));
        signatureSnapshots.backfillBatch(100);
        mockMvc.perform(get("/api/v1/conversations/" + direct).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.members[0].signature.phones[0].tel").value("+15550100200"))
                .andExpect(jsonPath("$.members[0].signature.sentAt").value("2026-01-03T09:00:00Z"))
                .andExpect(jsonPath("$.members[0].signature.fromOtherConversation").value(true))
                .andExpect(jsonPath("$.members[0].pastDetails[0].value").value("+1 555 010 0199"));
    }

    @Test
    void aMemberNamedFromTheirSignatureSaysSo() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", null));
        Participant carol = participants.save(new Participant(owner, "carol@acme.com", "Carol"));
        inbound("Quote", bob, List.of(me, carol), "Here it is.\n-- \nBob Builder\nHead of Sales",
                true, LocalDateTime.of(2026, 1, 1, 9, 0));
        participantService.backfillBatch(1000);
        String key = keyService.keyFor(List.of("bob@acme.com", "carol@acme.com"),
                ownerAddressService.addressesFor(owner));

        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Bob Builder, Carol"))
                .andExpect(jsonPath("$.members[0].displayName").value("Bob Builder"))
                .andExpect(jsonPath("$.members[0].nameFromSignature").value(true))
                .andExpect(jsonPath("$.members[0].signature.title").value("Head of Sales"))
                .andExpect(jsonPath("$.members[1].nameFromSignature").value(false));
    }

    @Test
    void ownMessagesCarryTheirDeliveryStateAndInboundOnesNone() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        inbound("Trip", bob, List.of(me), "Booked?", false, LocalDateTime.of(2026, 1, 1, 9, 0));
        EmailThread thread = threads.findAll().stream()
                .filter(t -> "Trip".equals(t.getSubject())).findFirst().orElseThrow();
        Message ok = outbound(thread, bob, "Yes, booked.", LocalDateTime.of(2026, 1, 1, 9, 5));
        Message bounced = outbound(thread, bob, "Also the hotel.", LocalDateTime.of(2026, 1, 1, 9, 6));
        bounced.markDeliveryFailed(LocalDateTime.of(2026, 1, 1, 9, 7), "550 5.1.1 no such user");
        messages.saveAndFlush(bounced);
        em.clear();
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));

        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runs", hasSize(2)))
                .andExpect(jsonPath("$.runs[0].messages[0].delivery").isEmpty())
                .andExpect(jsonPath("$.runs[0].messages[0].deliveryError").isEmpty())
                .andExpect(jsonPath("$.runs[1].outbound").value(true))
                .andExpect(jsonPath("$.runs[1].messages[0].id").value(ok.getId()))
                .andExpect(jsonPath("$.runs[1].messages[0].delivery").value("sent"))
                .andExpect(jsonPath("$.runs[1].messages[0].deliveryError").isEmpty())
                .andExpect(jsonPath("$.runs[1].messages[1].delivery").value("failed"))
                .andExpect(jsonPath("$.runs[1].messages[1].deliveryError").value("550 5.1.1 no such user"));
    }

    @Test
    void sharedListsTheConversationsFilesAndLinksNewestFirst() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        inbound("Lunch", bob, List.of(me), "Menu: https://example.com/menu", false,
                LocalDateTime.of(2026, 1, 1, 9, 0));
        EmailThread thread = threads.findAll().get(0);
        Message reply = outbound(thread, bob, "Agenda attached, see www.example.org too", LocalDateTime.of(2026, 1, 2, 9, 0));
        Message managed = messages.findById(reply.getId()).orElseThrow();
        managed.addAttachment(new Attachment(managed, "agenda.pdf", "application/pdf", 2048L, null));
        messages.saveAndFlush(managed);
        em.clear();
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));

        mockMvc.perform(get("/api/v1/conversations/" + key + "/shared").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value(key))
                .andExpect(jsonPath("$.files", hasSize(1)))
                .andExpect(jsonPath("$.files[0].filename").value("agenda.pdf"))
                .andExpect(jsonPath("$.files[0].mimeType").value("application/pdf"))
                .andExpect(jsonPath("$.files[0].sizeBytes").value(2048))
                .andExpect(jsonPath("$.files[0].downloadable").value(false))
                .andExpect(jsonPath("$.files[0].messageId").value(reply.getId()))
                .andExpect(jsonPath("$.files[0].sentAt").value("2026-01-02T09:00:00Z"))
                .andExpect(jsonPath("$.files[0].outbound").value(true))
                .andExpect(jsonPath("$.links", hasSize(1)))
                .andExpect(jsonPath("$.links[0].url").value("https://example.com/menu"))
                .andExpect(jsonPath("$.links[0].text").isEmpty())
                .andExpect(jsonPath("$.links[0].host").value("example.com"))
                .andExpect(jsonPath("$.links[0].outbound").value(false))
                .andExpect(jsonPath("$.links[0].sender.email").value("bob@acme.com"))
                .andExpect(jsonPath("$.links[0].sender.displayName").value("Bob Builder"))
                .andExpect(jsonPath("$.links[0].sentAt").value("2026-01-01T09:00:00Z"));
    }

    @Test
    void sharedOfAnUnknownConversationOrMailboxIsNotFound() throws Exception {
        mockMvc.perform(get("/api/v1/conversations/0123456789abcdef0123456789abcdef/shared")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob"));
        inbound("Hi", bob, List.of(me), "hello", false, LocalDateTime.of(2026, 1, 1, 9, 0));
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));
        mockMvc.perform(get("/api/v1/conversations/" + key + "/shared?mailboxId=999999")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/conversations/" + key + "/shared"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/conversations/" + key + "/shared")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.files", hasSize(0)))
                .andExpect(jsonPath("$.links", hasSize(0)));
    }

    private Message outbound(EmailThread thread, Participant to, String body, LocalDateTime at) {
        EmailThread managed = threads.findById(thread.getId()).orElseThrow();
        Message m = new Message(managed, me, "Re: " + managed.getSubject(), body, null, at);
        m.addRecipient(to, RecipientType.TO);
        m.markOutbound();
        Message saved = messages.save(m);
        managed.addMessage(saved, false);
        threads.saveAndFlush(managed);
        return saved;
    }

    private void inbound(String subject, Participant sender, List<Participant> to, String body,
                         boolean unread, LocalDateTime at) {
        EmailThread thread = threads.save(new EmailThread(owner, subject, "<" + subject + "@x>"));
        Message m = new Message(thread, sender, subject, body, null, at);
        for (Participant p : to) {
            m.addRecipient(p, RecipientType.TO);
        }
        thread.addMessage(messages.save(m), unread);
        if (!unread) {
            thread.markRead();
        }
        thread.setConversationKey(keyService.compute(thread, ownerAddressService.addressesFor(owner)));
        threads.saveAndFlush(thread);
        em.flush();
        em.clear();
    }

    @Test
    void renamingAContactChangesTitlesSendersAndSearchForThisUser() throws Exception {
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));
        inbound("Quote", bob, List.of(me), "Here it is.\n-- \nBob Builder\nHead of Sales",
                false, LocalDateTime.of(2026, 1, 1, 9, 0));
        String key = keyService.keyFor(List.of("bob@acme.com"), ownerAddressService.addressesFor(owner));

        rename("Bob@acme.com", " Dad ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("bob@acme.com"))
                .andExpect(jsonPath("$.displayName").value("Dad"))
                .andExpect(jsonPath("$.renamed").value(true))
                .andExpect(jsonPath("$.mailName").value("Bob Builder"))
                .andExpect(jsonPath("$.nameFromSignature").value(false))
                .andExpect(jsonPath("$.initials").value("D"))
                .andExpect(jsonPath("$.label").value("Dad"));
        rename("bob@acme.com", "Dad").andExpect(status().isOk());
        assertThat(events.stream(ContactsChangedEvent.class))
                .containsExactly(new ContactsChangedEvent(owner.getId(), "bob@acme.com"));
        em.flush();
        em.clear();

        mockMvc.perform(get("/api/v1/conversations").param("q", "dad").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].title").value("Dad"));
        mockMvc.perform(get("/api/v1/conversations/" + key).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.title").value("Dad"))
                .andExpect(jsonPath("$.members[0].renamed").value(true))
                .andExpect(jsonPath("$.members[0].mailName").value("Bob Builder"))
                // Still read with the name they sign with, which is not a job title.
                .andExpect(jsonPath("$.members[0].signature.title").value("Head of Sales"))
                .andExpect(jsonPath("$.runs[0].sender.displayName").value("Dad"));

        rename("bob@acme.com", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Bob Builder"))
                .andExpect(jsonPath("$.renamed").value(false));
    }

    @Test
    void renameRefusesUnknownContactsAndBadInput() throws Exception {
        participants.save(new Participant(owner, "bob@acme.com", "Bob Builder"));

        rename("nobody@acme.com", "X").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("not_found"));
        rename("ada@example.com", "X").andExpect(status().isNotFound());
        rename(" ", "X").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        rename("bob@acme.com", "x".repeat(101)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        mockMvc.perform(put("/api/v1/contacts/name").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"bob@acme.com\",\"name\":\"X\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(events.stream(ContactsChangedEvent.class)).isEmpty();
    }

    private ResultActions rename(String email, String name) throws Exception {
        return mockMvc.perform(put("/api/v1/contacts/name").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new ApiDtos.RenameContactRequest(email, name))));
    }
}

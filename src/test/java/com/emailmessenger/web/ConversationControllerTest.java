package com.emailmessenger.web;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.mockito.Mockito.doThrow;
import org.springframework.mail.MailSendException;
import com.emailmessenger.domain.Plan;
import com.emailmessenger.billing.UpgradeModal;
import com.emailmessenger.billing.PlanLimitKind;
import com.emailmessenger.billing.PlanLimitExceededException;
import com.emailmessenger.auth.UserService;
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
import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.service.ConversationKeyService;
import com.emailmessenger.service.ReplyService;
import com.emailmessenger.service.SignatureSnapshotService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Boots the real Thymeleaf stack for the unified chats experience: the list at
 * /chats, the 1:1 and group timelines at /chats/{key} (with the signature
 * panel / member dropdowns), and the reply round-trip. ReplyService is mocked
 * so no real email is sent.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ConversationControllerTest {

    private static final String GMAIL_SIG =
            "<div class=\"gmail_signature\" data-smartmail=\"gmail_signature\">";

    @Autowired MockMvc mockMvc;
    @Autowired UserService userService;
    @Autowired ConversationKeyService keyService;
    @Autowired OwnerAddressService ownerAddressService;
    @Autowired EmailThreadRepository threads;
    @Autowired MessageRepository messages;
    @Autowired ParticipantRepository participants;
    @Autowired MailAccountRepository mailAccounts;
    @Autowired UserRepository users;
    @Autowired SignatureSnapshotService signatureSnapshots;

    @MockitoBean ReplyService replyService;

    private User owner;
    private Participant me;
    private String adaKey;
    private String groupKey;

    @BeforeEach
    void setUp() {
        owner = userService.register("chat-user@example.com", "password1", "Owner");
        me = participants.save(new Participant(owner, "chat-user@example.com", "Owner"));
        Participant ada = participants.save(new Participant(owner, "ada@acme.com", "Ada Lovelace"));
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", "Bob Stone"));

        // 1:1 with Ada, carrying a signature.
        adaKey = seed("Invoice", ada, List.of(me),
                "<p>About the invoice.</p>" + GMAIL_SIG + "Ada · Acme · 555-1000</div>",
                LocalDateTime.of(2026, 1, 1, 9, 0));
        // Group with Ada + Bob.
        groupKey = seed("Project", ada, List.of(me, bob),
                "<p>Kickoff Monday.</p>" + GMAIL_SIG + "Ada · Acme</div>",
                LocalDateTime.of(2026, 1, 2, 9, 0));
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void chatsListShowsBothConversations() throws Exception {
        String body = mockMvc.perform(get("/chats"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("chat-list-row");
        assertThat(body).contains("Ada Lovelace");
        // Group row labels both people.
        assertThat(body).contains("Ada Lovelace, Bob Stone");
        assertThat(body).contains("Kickoff Monday");
        // The address tells apart two people with one name, on hover.
        assertThat(body).contains("title=\"ada@acme.com\"");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void oneToOneChatShowsTimelineAndPinnedSignature() throws Exception {
        String body = mockMvc.perform(get("/chats/{key}", adaKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("About the invoice");
        assertThat(body).contains("class=\"signature-rail\"");
        assertThat(body).contains("555-1000");
        // The signature's phone number becomes a tappable contact link.
        assertThat(body).contains("class=\"contact-card\"").contains("href=\"tel:5551000\"");
        // 1:1 → no group member dropdowns.
        assertThat(body).doesNotContain("class=\"member-list\"");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void aChatWithOneThreadHasNoThreadFilter() throws Exception {
        String body = mockMvc.perform(get("/chats/{key}", adaKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("id=\"threadFilter\"").doesNotContain("class=\"thread-chip\"")
                .doesNotContain("<button type=\"button\" class=\"thread-badge\"");
        assertThat(body).contains("data-thread-id=\"" + invoiceThreadId() + "\"");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void aChatMergingThreadsOffersThreadFilterChipsAndClickableBadges() throws Exception {
        Participant ada = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        seed("Lunch", ada, List.of(me), "<p>Lunch?</p>", LocalDateTime.of(2026, 1, 5, 9, 0));
        long lunchId = threadIdBySubject("Lunch");
        long invoiceId = threadIdBySubject("Invoice");

        String body = mockMvc.perform(get("/chats/{key}", adaKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).containsOnlyOnce("id=\"threadFilter\"").contains("All threads");
        // Newest activity first: Lunch (5 Jan) before Invoice (1 Jan).
        String chips = body.substring(body.indexOf("id=\"threadFilter\""), body.indexOf("id=\"messages\""));
        assertThat(chips.indexOf("data-thread-filter=\"" + lunchId + "\""))
                .isPositive()
                .isLessThan(chips.indexOf("data-thread-filter=\"" + invoiceId + "\""));
        assertThat(body).containsPattern(
                "<button type=\"button\" class=\"thread-badge\"[^>]*data-thread-filter=\"" + lunchId + "\"");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void groupChatListsEveryMemberInTheSidePanel() throws Exception {
        String body = mockMvc.perform(get("/chats/{key}", groupKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("class=\"member-list\"");
        assertThat(body).contains("Ada Lovelace");
        assertThat(body).contains("Bob Stone");
        // Header reflects a group.
        assertThat(body).contains("2 people");
        // "Ada · Acme" names no phone or site; the role shortcut still shows.
        assertThat(body).contains("class=\"contact-role\"");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void sendingByDefaultPostsANewEmailAndRecordsAYouBubble() throws Exception {
        long before = messages.count();

        mockMvc.perform(post("/chats/{key}/send", adaKey)
                        .param("subject", "Quick question")
                        .param("body", "Are we still on for Friday?")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chats/" + adaKey));

        // No "reply" flag → a brand-new email with the given subject, recorded as a bubble.
        verify(replyService).sendNewEmail(eq("Quick question"), eq("Are we still on for Friday?"),
                anyList(), anyList(), anyString(), anyString());
        assertThat(messages.count()).isEqualTo(before + 1);
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void sendAppendsTheSendingAccountsSignature() throws Exception {
        MailAccount account = new MailAccount(owner, "imap.example.com", 993, true,
                "chat-user@example.com", "cipher");
        account.setSignature("Owner\nAcme Corp");
        mailAccounts.save(account);

        mockMvc.perform(post("/chats/{key}/send", adaKey)
                        .param("subject", "Quick question")
                        .param("body", "Are we still on for Friday?")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection());

        // The sole connected mailbox is the sending account; its signature goes
        // out under the standard "-- " delimiter.
        verify(replyService).sendNewEmail(eq("Quick question"),
                eq("Are we still on for Friday?\n\n-- \nOwner\nAcme Corp"),
                anyList(), anyList(), eq("chat-user@example.com"), anyString());
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void hubSendUsesTheDefaultSendingAccount() throws Exception {
        mailAccounts.save(new MailAccount(owner, "imap.example.com", 993, true,
                "first@example.com", "cipher"));
        MailAccount second = mailAccounts.save(new MailAccount(owner, "imap.example.com", 993, true,
                "second@example.com", "cipher"));
        owner.setDefaultMailAccount(second);
        users.save(owner);

        mockMvc.perform(post("/chats/{key}/send", adaKey)
                        .param("subject", "From the hub")
                        .param("body", "Which account sends this?")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection());

        // No ?mailbox= scope and two accounts: the preferred default wins over
        // the login-email fallback.
        verify(replyService).sendNewEmail(eq("From the hub"), eq("Which account sends this?"),
                anyList(), anyList(), eq("second@example.com"), anyString());
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void eachBubbleOffersAReplyThatTargetsIt() throws Exception {
        long invoice = invoiceMessageId();
        String body = mockMvc.perform(get("/chats/{key}", adaKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("data-reply-to=\"" + invoice + "\"");
        assertThat(body).contains("name=\"replyTo\"");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void aBubbleWhoseSignatureReplacedAPhoneNumberSaysSo() throws Exception {
        Participant ada = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        seed("Moved", ada, List.of(me),
                "<p>New office.</p>" + GMAIL_SIG + "Ada · Acme · 555-2000</div>",
                LocalDateTime.of(2026, 1, 3, 9, 0));

        String body = mockMvc.perform(get("/chats/{key}", adaKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).containsOnlyOnce("class=\"signature-change\"");
        assertThat(body.replaceAll("\\s+", " "))
                .contains("<span>Ada Lovelace</span>’s <span>phone number</span> changed: "
                        + "<span>555-1000</span> → <span>555-2000</span>");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void theRailListsReplacedDetailsAsPreviously() throws Exception {
        Participant ada = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        seed("Moved", ada, List.of(me),
                "<p>New office.</p>" + GMAIL_SIG + "Ada · Acme · 555-2000</div>",
                LocalDateTime.of(2026, 1, 3, 9, 0));

        String body = mockMvc.perform(get("/chats/{key}", adaKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).containsOnlyOnce("class=\"contact-past\"");
        assertThat(body.replaceAll("\\s+", " "))
                .contains("Phone number</span> <span class=\"contact-past-value\">555-1000</span>")
                .contains("until 3 Jan 2026");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void theRailShowsACardFromAnotherConversationAndSaysWhere() throws Exception {
        Participant bob = participants.findByOwnerAndEmail(owner, "bob@acme.com").orElseThrow();
        Participant ada = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        seed("Plans", bob, List.of(me, ada),
                "<p>Agreed.</p>" + GMAIL_SIG + "Bob · Stone Ltd · 555-3000</div>",
                LocalDateTime.of(2026, 1, 3, 9, 0));
        String bobKey = seed("Lunch", bob, List.of(me), "<p>Lunch?</p>", LocalDateTime.of(2026, 1, 4, 9, 0));
        signatureSnapshots.backfillBatch(100);

        String body = mockMvc.perform(get("/chats/{key}", bobKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("href=\"tel:5553000\"")
                .contains("From their email of 3 Jan 2026")
                .doesNotContain("No signature on file yet");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void aBouncedBubbleSaysNotDeliveredWithTheReason() throws Exception {
        EmailThread thread = threads.findById(invoiceThreadId()).orElseThrow();
        Message sent = new Message(thread, me, "Re: Invoice", "Paid.", null, LocalDateTime.of(2026, 1, 1, 10, 0));
        sent.markOutbound();
        sent.markDeliveryFailed(LocalDateTime.of(2026, 1, 1, 10, 1), "550 5.1.1 mailbox unavailable");
        thread.addMessage(messages.save(sent), false);
        threads.saveAndFlush(thread);

        String body = mockMvc.perform(get("/chats/{key}", adaKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).containsOnlyOnce("class=\"bubble-failed\"")
                .contains("title=\"550 5.1.1 mailbox unavailable\"")
                .contains("Not delivered");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void sendAgainOnABouncedBubbleResendsItAndThenOffersItNoMore() throws Exception {
        EmailThread thread = threads.findById(invoiceThreadId()).orElseThrow();
        Message sent = new Message(thread, me, "Re: Invoice", "Paid.", null, LocalDateTime.of(2026, 1, 1, 10, 0));
        sent.markOutbound();
        sent.markDeliveryFailed(LocalDateTime.of(2026, 1, 1, 10, 1), "550 5.1.1 mailbox unavailable");
        long failedId = messages.save(sent).getId();
        thread.addMessage(sent, false);
        threads.saveAndFlush(thread);
        String resendPath = "/chats/" + adaKey + "/messages/" + failedId + "/resend";

        assertThat(mockMvc.perform(get("/chats/{key}", adaKey)).andReturn().getResponse().getContentAsString())
                .contains("action=\"" + resendPath)
                .contains("Send again");

        mockMvc.perform(post(resendPath).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chats/" + adaKey))
                .andExpect(flash().attribute("successMessage", "Sent again."));
        verify(replyService).sendAgain(eq("Re: Invoice"), any(), eq("Paid."), eq(List.of()),
                eq(List.of("ada@acme.com")), any(), anyString());

        String after = mockMvc.perform(get("/chats/{key}", adaKey)).andReturn().getResponse().getContentAsString();
        assertThat(after).doesNotContain(resendPath).contains("Sent again");

        mockMvc.perform(post(resendPath).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(redirectedUrl("/chats/" + adaKey))
                .andExpect(flash().attributeExists("sendError"));
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void replyToAnswersThatBubblesMessage() throws Exception {
        long invoice = invoiceMessageId();
        mockMvc.perform(post("/chats/{key}/send", adaKey)
                        .param("body", "Paid today.")
                        .param("replyTo", String.valueOf(invoice))
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chats/" + adaKey))
                .andExpect(flash().attribute("successMessage", "Reply sent."));

        // seed() stores no Message-ID, so the reply carries no threading headers.
        verify(replyService).sendReply(eq(new ReplyService.Threading(invoiceThreadId(), "Invoice", null, null)),
                eq("Paid today."), anyList(), eq(List.of("ada@acme.com")), anyString(), anyString());
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void aThreadInTheUrlIsPickedAndTheReplyBoxAnswersIt() throws Exception {
        Participant ada = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        seed("Lunch", ada, List.of(me), "<p>Lunch?</p>", LocalDateTime.of(2026, 1, 5, 9, 0));
        long invoiceId = threadIdBySubject("Invoice");

        String body = mockMvc.perform(get("/chats/{key}", adaKey).param("thread", String.valueOf(invoiceId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).containsPattern("data-thread-filter=\"" + invoiceId + "\"[^>]*aria-pressed=\"true\"")
                .containsPattern("data-thread-filter=\"\"[^>]*aria-pressed=\"false\"")
                .containsPattern("name=\"thread\" value=\"" + invoiceId + "\"");

        String pane = mockMvc.perform(get("/chats/{key}/pane", adaKey).param("thread", String.valueOf(invoiceId)))
                .andReturn().getResponse().getContentAsString();
        assertThat(pane).containsPattern("name=\"thread\" value=\"" + invoiceId + "\"");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void openingOnAPickedThreadMarksOnlyThatThreadRead() throws Exception {
        Participant ada = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        seed("Lunch", ada, List.of(me), "<p>Lunch?</p>", LocalDateTime.of(2026, 1, 5, 9, 0));
        long lunchId = threadIdBySubject("Lunch");
        long invoiceId = threadIdBySubject("Invoice");

        String body = mockMvc.perform(get("/chats/{key}", adaKey).param("thread", String.valueOf(invoiceId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).containsPattern("data-thread-filter=\"" + lunchId + "\" data-thread-unread=\"1\"");

        // Still unread on the next opening, so it is offered again; the picked one is read.
        String pane = mockMvc.perform(get("/chats/{key}/pane", adaKey).param("thread", String.valueOf(invoiceId)))
                .andReturn().getResponse().getContentAsString();
        assertThat(pane).containsPattern("data-thread-filter=\"" + lunchId + "\" data-thread-unread=\"1\"");
        assertThat(pane).containsPattern("data-thread-filter=\"" + invoiceId + "\" data-thread-unread=\"0\"");

        // Opening on every thread marks them all.
        mockMvc.perform(get("/chats/{key}/pane", adaKey)).andExpect(status().isOk());
        assertThat(threads.findById(lunchId).orElseThrow().isUnread()).isFalse();
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void pickingAChipMarksThatThreadRead() throws Exception {
        Participant ada = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        seed("Lunch", ada, List.of(me), "<p>Lunch?</p>", LocalDateTime.of(2026, 1, 5, 9, 0));
        long lunchId = threadIdBySubject("Lunch");
        long invoiceId = threadIdBySubject("Invoice");

        mockMvc.perform(post("/chats/{key}/read", adaKey).param("thread", String.valueOf(lunchId)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/chats/{key}/read", adaKey).param("thread", "987654321").with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/chats/{key}/read", "nope").with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isNotFound());
        assertThat(threads.findById(lunchId).orElseThrow().isUnread()).isTrue();

        mockMvc.perform(post("/chats/{key}/read", adaKey).param("thread", String.valueOf(lunchId)).with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isNoContent());
        assertThat(threads.findById(lunchId).orElseThrow().isUnread()).isFalse();
        assertThat(threads.findById(invoiceId).orElseThrow().isUnread()).isTrue();

        mockMvc.perform(post("/chats/{key}/read", adaKey).with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isNoContent());
        assertThat(threads.findById(invoiceId).orElseThrow().isUnread()).isFalse();
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void aStaleOrJunkThreadInTheUrlShowsAllThreads() throws Exception {
        Participant ada = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        seed("Lunch", ada, List.of(me), "<p>Lunch?</p>", LocalDateTime.of(2026, 1, 5, 9, 0));

        for (String junk : List.of("987654321", "seven")) {
            String body = mockMvc.perform(get("/chats/{key}", adaKey).param("thread", junk))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).containsPattern("data-thread-filter=\"\"[^>]*aria-pressed=\"true\"")
                    .containsPattern("name=\"thread\" value=\"\"");
        }
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void sendingWithAPickedThreadContinuesItAndKeepsThePick() throws Exception {
        Participant ada = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        seed("Lunch", ada, List.of(me), "<p>Lunch?</p>", LocalDateTime.of(2026, 1, 5, 9, 0));
        long invoiceId = threadIdBySubject("Invoice");

        mockMvc.perform(post("/chats/{key}/send", adaKey)
                        .param("body", "Paid today.")
                        .param("thread", String.valueOf(invoiceId))
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chats/" + adaKey + "?thread=" + invoiceId))
                .andExpect(flash().attribute("successMessage", "Reply sent."));

        // The older Invoice thread, not the latest (Lunch) one.
        verify(replyService).sendReply(eq(new ReplyService.Threading(invoiceId, "Invoice", null, null)),
                eq("Paid today."), anyList(), eq(List.of("ada@acme.com")), anyString(), anyString());
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void sendingToAThreadOfAnotherConversationSendsNothing() throws Exception {
        mockMvc.perform(post("/chats/{key}/send", groupKey)
                        .param("body", "Wrong chat")
                        .param("thread", String.valueOf(invoiceThreadId()))
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chats/" + groupKey))
                .andExpect(flash().attribute("sendError", "That email thread is not in this conversation."));

        verifyNoInteractions(replyService);
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void replyToAMessageOfAnotherConversationSendsNothing() throws Exception {
        long invoice = invoiceMessageId();
        mockMvc.perform(post("/chats/{key}/send", groupKey)
                        .param("body", "Wrong chat")
                        .param("replyTo", String.valueOf(invoice))
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chats/" + groupKey))
                .andExpect(flash().attribute("sendError", "That message is not in this conversation."));

        verifyNoInteractions(replyService);
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void markingAsReplyContinuesTheExistingThread() throws Exception {
        mockMvc.perform(post("/chats/{key}/send", adaKey)
                        .param("body", "On it, thanks!")
                        .param("asReply", "true")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chats/" + adaKey));

        verify(replyService).sendReply(any(ReplyService.Threading.class), anyString(),
                anyList(), anyList(), anyString(), anyString());
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void searchFiltersConversationsByParticipant() throws Exception {
        String body = mockMvc.perform(get("/chats").param("q", "Bob"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // Only the group (which includes Bob) matches; the Ada 1:1 is filtered out.
        assertThat(body).contains("Bob Stone");
        assertThat(body).contains("Kickoff Monday");
        assertThat(body).doesNotContain("About the invoice");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void chatPaneReturnsJustTheConversationFragment() throws Exception {
        String body = mockMvc.perform(get("/chats/{key}/pane", adaKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // The pane fragment: the conversation + reply box, but not the whole page.
        assertThat(body).contains("About the invoice");
        assertThat(body).contains("reply-form");
        assertThat(body).doesNotContain("chat-workspace");
        assertThat(body).doesNotContain("app-nav");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void openingAConversationMarksItRead() throws Exception {
        assertThat(threads.findThreadsByConversationKey(owner, adaKey).get(0).isUnread()).isTrue();

        mockMvc.perform(get("/chats/{key}", adaKey)).andExpect(status().isOk());

        assertThat(threads.findThreadsByConversationKey(owner, adaKey).get(0).isUnread()).isFalse();
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void unknownConversationRedirectsToChats() throws Exception {
        mockMvc.perform(get("/chats/{key}", "deadbeefdeadbeefdeadbeefdeadbeef"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/chats"));
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void singleAccountViewShowsEveryConversationLikeTheHub() throws Exception {
        // One connected mailbox whose address is NOT a participant in the seeded
        // chats (they were delivered to chat-user@example.com). With a single
        // account, scoping it must still show all conversations, not just the
        // ones whose headers carry the mailbox address.
        MailAccount account = mailAccounts.save(new MailAccount(
                owner, "imap.solo.com", 993, true, "solo@solo.com", "ciphertext"));

        String scoped = mockMvc.perform(get("/chats").param("mailbox", account.getId().toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(scoped).contains("Ada Lovelace");
        assertThat(scoped).contains("Bob Stone");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void dashboardShowsTriageTiles() throws Exception {
        String body = mockMvc.perform(get("/chats"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("dash-tiles");
        assertThat(body).contains("Awaiting");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void newMessageFormRenders() throws Exception {
        mockMvc.perform(get("/chats/new"))
                .andExpect(status().isOk())
                .andExpect(view().name("compose"));
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void composingANewMessageSendsAndRedirectsToTheConversation() throws Exception {
        long before = messages.count();

        mockMvc.perform(post("/chats/new")
                        .param("to", "newperson@acme.com")
                        .param("subject", "Hello there")
                        .param("body", "Starting a new conversation.")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/chats/*"));

        verify(replyService).sendNewEmail(eq("Hello there"), eq("Starting a new conversation."),
                anyList(), anyList(), anyString(), anyString());
        assertThat(messages.count()).isEqualTo(before + 1);
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void composingWithNoRecipientRedisplaysTheFormWithAnError() throws Exception {
        mockMvc.perform(post("/chats/new")
                        .param("to", "   ")
                        .param("body", "no recipient")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("compose"))
                .andExpect(model().attribute("composeError", "Add at least one valid recipient email address."));
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void sendingAnEmptyMessageRedisplaysTheChatWithAFieldError() throws Exception {
        String body = mockMvc.perform(post("/chats/{key}/send", adaKey)
                        .param("body", "  ")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("chat"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("Add a message or an attachment.");
        verifyNoInteractions(replyService);
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void railListsTheFilesAndLinksSharedInTheChat() throws Exception {
        Participant ada = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        String key = seed("Docs", ada, List.of(me),
                "<p>Specs at <a href=\"https://www.acme.com/specs\">the spec page</a></p>",
                LocalDateTime.of(2026, 1, 3, 9, 0));
        assertThat(key).isEqualTo(adaKey);

        String body = mockMvc.perform(get("/chats/{key}", adaKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("class=\"shared-card\"").contains("Links (1)")
                .contains("href=\"https://www.acme.com/specs\"").contains("the spec page")
                .contains("acme.com");
        assertThat(body).doesNotContain("Files (");

        String groupBody = mockMvc.perform(get("/chats/{key}", groupKey))
                .andReturn().getResponse().getContentAsString();
        assertThat(groupBody).doesNotContain("class=\"shared-card\"");
    }

    private String seed(String subject, Participant sender, List<Participant> to, String html,
                        LocalDateTime at) {
        EmailThread thread = threads.save(new EmailThread(owner, subject, "<" + subject + "@x>"));
        Message m = new Message(thread, sender, subject, "plain", html, at);
        for (Participant p : to) {
            m.addRecipient(p, RecipientType.TO);
        }
        thread.addMessage(messages.save(m), true);
        thread.setConversationKey(keyService.compute(thread, ownerAddressService.addressesFor(owner)));
        threads.saveAndFlush(thread);
        return thread.getConversationKey();
    }

    private long threadIdBySubject(String subject) {
        return threads.findThreadsByConversationKey(owner, adaKey).stream()
                .filter(t -> subject.equals(t.getSubject())).findFirst().orElseThrow().getId();
    }

    private long invoiceThreadId() {
        return threads.findThreadsByConversationKey(owner, adaKey).get(0).getId();
    }

    private long invoiceMessageId() {
        return messages.findByThreadIdOrderBySentAtAsc(invoiceThreadId()).get(0).getId();
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void aGroupMessageIsShownUnderTheOneWhoWroteIt() throws Exception {
        Participant ada = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        Participant bob = participants.findByOwnerAndEmail(owner, "bob@acme.com").orElseThrow();
        EmailThread thread = threads.findThreadsByConversationKey(owner, groupKey).get(0);
        LocalDateTime at = LocalDateTime.of(2026, 1, 20, 9, 0);
        thread.addMessage(messages.save(new Message(thread, ada, "S", "from ada", null, at)), true);
        thread.addMessage(messages.save(new Message(thread, bob, "S", "from bob", null, at.plusMinutes(1))), true);
        threads.saveAndFlush(thread);

        String body = mockMvc.perform(get("/chats/{key}/pane", groupKey))
                .andReturn().getResponse().getContentAsString();

        String bobsRun = body.substring(body.indexOf("from ada"), body.indexOf("from bob"));
        assertThat(bobsRun).contains("<span class=\"bubble-sender\">Bob Stone</span>");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void aReplyTheMailServerRefusesKeepsItsText() throws Exception {
        doThrow(new MailSendException("refused")).when(replyService)
                .sendReply(any(), anyString(), anyList(), anyList(), anyString(), anyString());
        long before = messages.count();

        String body = mockMvc.perform(post("/chats/{key}/send", adaKey)
                        .param("body", "Do not lose me")
                        .param("asReply", "true")
                        .with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isBadGateway())
                .andExpect(view().name("chat"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains(">Do not lose me</textarea>").contains("Your message was not sent");
        assertThat(messages.count()).isEqualTo(before);
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void aNewMessageTheMailServerRefusesKeepsTheForm() throws Exception {
        doThrow(new MailSendException("refused")).when(replyService)
                .sendNewEmail(anyString(), anyString(), anyList(), anyList(), anyString(), anyString());

        String body = mockMvc.perform(post("/chats/new")
                        .param("to", "newperson@acme.com")
                        .param("subject", "Hello there")
                        .param("body", "Do not lose me")
                        .with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isBadGateway())
                .andExpect(view().name("compose"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("value=\"newperson@acme.com\"").contains("value=\"Hello there\"")
                .contains(">Do not lose me</textarea>").contains("Your message was not sent");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void contactSuggestionsCarryWhatTheToFieldShows() throws Exception {
        mockMvc.perform(get("/contacts/suggest").param("q", "love"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].email").value("ada@acme.com"))
                .andExpect(jsonPath("$[0].name").value("Ada Lovelace"))
                .andExpect(jsonPath("$[0].initials").value("AL"));
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void theChatsPageShowsWhatARedirectHadToSay() throws Exception {
        String body = mockMvc.perform(get("/chats")
                        .flashAttr("teamFlash", "joined")
                        .flashAttr("upgradeModal", UpgradeModal.fromException(
                                new PlanLimitExceededException(Plan.FREE, PlanLimitKind.MAILBOX_COUNT, 3, 3))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("You joined the team.")
                .contains("Your plan includes 3 mailboxes")
                .contains("action=\"/billing/checkout\"");
    }

    @Test
    @WithMockUser(username = "chat-user@example.com")
    void aMailboxThatStoppedSyncingIsSaidSoAboveTheChats() throws Exception {
        MailAccount account = mailAccounts.save(
                new MailAccount(owner, "imap.example.com", 993, true, "work@example.com", "enc"));
        assertThat(chatsPage()).doesNotContain("has stopped arriving");

        account.recordPollFailure(1);
        mailAccounts.saveAndFlush(account);

        assertThat(chatsPage()).contains("New mail for work@example.com has stopped arriving.");
    }

    private String chatsPage() throws Exception {
        return mockMvc.perform(get("/chats")).andReturn().getResponse().getContentAsString();
    }
}

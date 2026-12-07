package com.emailmessenger.email;

import com.emailmessenger.billing.PlanLimitExceededException;
import com.emailmessenger.domain.DeliveryStatus;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.web.ConversationChangedEvent;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.Optional;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
@RecordApplicationEvents
class EmailImportServiceTest {

    @Autowired EmailImportService importService;
    @Autowired MessageRepository messageRepo;
    @Autowired EmailThreadRepository threadRepo;
    @Autowired ParticipantRepository participantRepo;
    @Autowired UserRepository userRepo;
    @Autowired ApplicationEvents events;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = userRepo.save(new User("import-owner@test.com", "hash", "Owner"));
    }

    @Test
    void outboundImportMarksMessageSentAndLeavesFreshThreadRead() throws Exception {
        MimeMessage mail = plainMessage("<sent1@test.com>", "Proposal", "import-owner@test.com",
                null, null, "Here's the proposal I sent.");

        Optional<Message> result = importService.importMessage(mail, owner, true);

        assertThat(result).isPresent();
        Message msg = result.get();
        assertThat(msg.isOutbound()).isTrue();
        // A thread created solely by a sent message isn't flagged unread.
        assertThat(msg.getThread().isUnread()).isFalse();
    }

    @Test
    void outboundImportDoesNotFlagExistingThreadUnread() throws Exception {
        // Received message creates the thread (unread), then the user views it.
        importService.importMessage(
                plainMessage("<inb@test.com>", "Question", "alice@test.com", null, null, "Q?"), owner);
        Message root = messageRepo.findByMessageIdHeaderAndOwner("<inb@test.com>", owner).orElseThrow();
        root.getThread().markRead();
        threadRepo.save(root.getThread());

        // Our sent reply imported from the Sent folder must not re-flag it unread.
        MimeMessage reply = plainMessage("<sent2@test.com>", "Re: Question", "import-owner@test.com",
                "<inb@test.com>", null, "A.");
        importService.importMessage(reply, owner, true);

        assertThat(messageRepo.findByMessageIdHeaderAndOwner("<inb@test.com>", owner)
                .orElseThrow().getThread().isUnread()).isFalse();
    }

    @Test
    void aBounceMarksTheOutboundMessageFailedAndIsNotImported() throws Exception {
        Message sent = importService.importMessage(plainMessage("<out1@test.com>", "Hello",
                "import-owner@test.com", null, null, "Hi Bob"), owner, true).orElseThrow();
        long threadsBefore = threadRepo.count();

        Optional<Message> result = importService.importMessage(
                BounceMessages.failed("<out1@test.com>", "bob@acme.com", "550 5.1.1 User unknown"), owner);

        assertThat(result).isEmpty();
        assertThat(threadRepo.count()).isEqualTo(threadsBefore);
        Message reloaded = messageRepo.findById(sent.getId()).orElseThrow();
        assertThat(reloaded.getDeliveryStatus()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(reloaded.getDeliveryError()).isEqualTo("bob@acme.com: 550 5.1.1 User unknown");
        assertThat(events.stream(ConversationChangedEvent.class))
                .anySatisfy(e -> {
                    assertThat(e.kind()).isEqualTo(ConversationChangedEvent.Kind.DELIVERY_FAILED);
                    assertThat(e.conversationKeys()).containsExactly(reloaded.getThread().getConversationKey());
                });
    }

    @Test
    void aSecondBounceForAnotherRecipientAddsItsReasonOnce() throws Exception {
        Message sent = importService.importMessage(plainMessage("<out2@test.com>", "Hello",
                "import-owner@test.com", null, null, "Hi all"), owner, true).orElseThrow();

        importService.importMessage(BounceMessages.failed("<out2@test.com>", "bob@acme.com", "550 no such user"), owner);
        importService.importMessage(BounceMessages.failed("<out2@test.com>", "cy@acme.com", "552 mailbox full"), owner);
        importService.importMessage(BounceMessages.failed("<out2@test.com>", "cy@acme.com", "552 mailbox full"), owner);

        assertThat(messageRepo.findById(sent.getId()).orElseThrow().getDeliveryError())
                .isEqualTo("bob@acme.com: 550 no such user; cy@acme.com: 552 mailbox full");
        assertThat(events.stream(ConversationChangedEvent.class)
                .filter(e -> e.kind() == ConversationChangedEvent.Kind.DELIVERY_FAILED)).hasSize(2);
    }

    @Test
    void delayNoticesAndUnmatchedBouncesAreDroppedWithoutChangingAnything() throws Exception {
        Message sent = importService.importMessage(plainMessage("<out3@test.com>", "Hello",
                "import-owner@test.com", null, null, "Hi"), owner, true).orElseThrow();
        Message received = importService.importMessage(plainMessage("<in3@test.com>", "Hey",
                "bob@acme.com", null, null, "Hey"), owner).orElseThrow();
        long threadsBefore = threadRepo.count();

        assertThat(importService.importMessage(
                BounceMessages.delayed("<out3@test.com>", "bob@acme.com"), owner)).isEmpty();
        assertThat(importService.importMessage(
                BounceMessages.failed("<unknown@test.com>", "bob@acme.com", "550"), owner)).isEmpty();
        // A report naming a received message never marks it.
        assertThat(importService.importMessage(
                BounceMessages.failed("<in3@test.com>", "bob@acme.com", "550"), owner)).isEmpty();

        assertThat(threadRepo.count()).isEqualTo(threadsBefore);
        assertThat(messageRepo.findById(sent.getId()).orElseThrow().getDeliveryStatus())
                .isEqualTo(DeliveryStatus.SENT);
        assertThat(messageRepo.findById(received.getId()).orElseThrow().getDeliveryStatus()).isNull();
        assertThat(events.stream(ConversationChangedEvent.class)
                .filter(e -> e.kind() == ConversationChangedEvent.Kind.DELIVERY_FAILED)).isEmpty();
    }

    @Test
    void importCreatesThreadAndMessage() throws Exception {
        MimeMessage mail = plainMessage("<root@test.com>", "Hello project", "alice@test.com", null, null,
                "Hey team, kicking off the project.");

        Optional<Message> result = importService.importMessage(mail, owner);

        assertThat(result).isPresent();
        Message msg = result.get();
        assertThat(msg.getId()).isNotNull();
        assertThat(msg.getSubject()).isEqualTo("Hello project");
        assertThat(msg.getBodyPlain()).isEqualTo("Hey team, kicking off the project.");
        assertThat(msg.getThread()).isNotNull();
        assertThat(msg.getThread().getRootMessageId()).isEqualTo("<root@test.com>");
        assertThat(msg.getThread().getOwner().getId()).isEqualTo(owner.getId());
        assertThat(msg.getSender().getEmail()).isEqualTo("alice@test.com");
    }

    @Test
    void replyViaInReplyToJoinsExistingThread() throws Exception {
        importService.importMessage(
                plainMessage("<root@test.com>", "Project update", "alice@test.com", null, null, "First."),
                owner);

        MimeMessage reply = plainMessage("<reply@test.com>", "Re: Project update", "bob@test.com",
                "<root@test.com>", null, "Got it.");
        Optional<Message> result = importService.importMessage(reply, owner);

        assertThat(result).isPresent();
        Message replyMsg = result.get();
        Message rootMsg = messageRepo.findByMessageIdHeaderAndOwner("<root@test.com>", owner).orElseThrow();
        assertThat(replyMsg.getThread().getId()).isEqualTo(rootMsg.getThread().getId());
        assertThat(replyMsg.getThread().getMessageCount()).isEqualTo(2);
    }

    @Test
    void replyViaReferencesJoinsExistingThread() throws Exception {
        importService.importMessage(
                plainMessage("<msg1@test.com>", "Topic", "alice@test.com", null, null, "Original."),
                owner);

        MimeMessage reply = plainMessage("<msg2@test.com>", "Re: Topic", "carol@test.com",
                null, "<msg1@test.com>", "Following up.");
        Optional<Message> result = importService.importMessage(reply, owner);

        assertThat(result).isPresent();
        Message rootMsg = messageRepo.findByMessageIdHeaderAndOwner("<msg1@test.com>", owner).orElseThrow();
        assertThat(result.get().getThread().getId()).isEqualTo(rootMsg.getThread().getId());
    }

    @Test
    void duplicateMessageIdIsSkipped() throws Exception {
        MimeMessage mail = plainMessage("<dup@test.com>", "Dupe", "alice@test.com", null, null, "Body.");
        importService.importMessage(mail, owner);
        Optional<Message> second = importService.importMessage(mail, owner);

        assertThat(second).isEmpty();
        assertThat(messageRepo.findAll().stream()
                .filter(m -> "<dup@test.com>".equals(m.getMessageIdHeader())).count()).isEqualTo(1);
    }

    @Test
    void senderParticipantIsDeduplicated() throws Exception {
        importService.importMessage(
                plainMessage("<m1@test.com>", "First", "alice@test.com", null, null, "A."), owner);
        importService.importMessage(
                plainMessage("<m2@test.com>", "Second", "alice@test.com", null, null, "B."), owner);

        assertThat(participantRepo.findAll().stream()
                .filter(p -> "alice@test.com".equals(p.getEmail())).count()).isEqualTo(1);
    }

    @Test
    void sameMessageIdInTwoOwnersStaysIsolated() throws Exception {
        User other = userRepo.save(new User("other-owner@test.com", "h", null));

        importService.importMessage(
                plainMessage("<shared@test.com>", "Shared", "alice@test.com", null, null, "A."), owner);
        importService.importMessage(
                plainMessage("<shared@test.com>", "Shared", "alice@test.com", null, null, "A."), other);

        // Each owner gets their own thread for the same shared Message-ID.
        assertThat(messageRepo.findByMessageIdHeaderAndOwner("<shared@test.com>", owner))
                .isPresent();
        assertThat(messageRepo.findByMessageIdHeaderAndOwner("<shared@test.com>", other))
                .isPresent();
        assertThat(threadRepo.findByRootMessageIdAndOwner("<shared@test.com>", owner).orElseThrow()
                .getOwner().getId()).isEqualTo(owner.getId());
        assertThat(threadRepo.findByRootMessageIdAndOwner("<shared@test.com>", other).orElseThrow()
                .getOwner().getId()).isEqualTo(other.getId());
    }

    @Test
    void replyInOtherOwnersThreadStartsNewThread() throws Exception {
        User other = userRepo.save(new User("other-owner2@test.com", "h", null));

        // Owner has the root message.
        importService.importMessage(
                plainMessage("<root2@test.com>", "Topic", "alice@test.com", null, null, "First."), owner);

        // Different user receives a reply to the same Message-ID — must NOT join owner's thread.
        MimeMessage reply = plainMessage("<reply2@test.com>", "Re: Topic", "bob@test.com",
                "<root2@test.com>", null, "Got it.");
        Optional<Message> result = importService.importMessage(reply, other);

        assertThat(result).isPresent();
        assertThat(result.get().getThread().getOwner().getId()).isEqualTo(other.getId());
        // The reply opened its own (orphan) thread for the other user.
        assertThat(threadRepo.findByOwnerOrderByUpdatedAtDesc(other,
                org.springframework.data.domain.PageRequest.of(0, 10)).getContent()).hasSize(1);
    }

    @Test
    void toAndCcRecipientsAreCaptured() throws Exception {
        Session session = Session.getInstance(new Properties());
        MimeMessage mail = new MimeMessage(session);
        mail.setHeader("Message-ID", "<recipients@test.com>");
        mail.setSubject("Recipients test");
        mail.setFrom(new InternetAddress("sender@test.com"));
        mail.setRecipients(jakarta.mail.Message.RecipientType.TO,
                InternetAddress.parse("to1@test.com, to2@test.com"));
        mail.setRecipients(jakarta.mail.Message.RecipientType.CC,
                InternetAddress.parse("cc1@test.com"));
        mail.setText("Body.");
        mail.setSentDate(new Date());

        Optional<Message> result = importService.importMessage(mail, owner);

        assertThat(result).isPresent();
        Message msg = result.get();
        long toCount = msg.getRecipients().stream()
                .filter(r -> RecipientType.TO == r.getRecipientType()).count();
        long ccCount = msg.getRecipients().stream()
                .filter(r -> RecipientType.CC == r.getRecipientType()).count();
        assertThat(toCount).isEqualTo(2);
        assertThat(ccCount).isEqualTo(1);
    }

    @Test
    void bccRecipientsAreCaptured() throws Exception {
        Session session = Session.getInstance(new Properties());
        MimeMessage mail = new MimeMessage(session);
        mail.setHeader("Message-ID", "<bcc@test.com>");
        mail.setSubject("BCC test");
        mail.setFrom(new InternetAddress("sender@test.com"));
        mail.setRecipients(jakarta.mail.Message.RecipientType.TO,
                InternetAddress.parse("to@test.com"));
        mail.setRecipients(jakarta.mail.Message.RecipientType.BCC,
                InternetAddress.parse("hidden@test.com"));
        mail.setText("Body.");
        mail.setSentDate(new Date());

        Optional<Message> result = importService.importMessage(mail, owner);

        assertThat(result).isPresent();
        long bccCount = result.get().getRecipients().stream()
                .filter(r -> RecipientType.BCC == r.getRecipientType()).count();
        assertThat(bccCount).isEqualTo(1);
    }

    @Test
    void importingNewThreadPastFreeCapThrowsForFreeUser() throws Exception {
        for (int i = 0; i < 500; i++) {
            threadRepo.save(new EmailThread(owner, "seeded " + i, "<seed" + i + "@t>"));
        }

        MimeMessage mail = plainMessage("<over@test.com>", "Over the cap",
                "alice@test.com", null, null, "Body.");

        // Free is capped at 500 threads of history; with no paid subscription the
        // owner is on Free, so the 501st new thread is blocked.
        assertThatThrownBy(() -> importService.importMessage(mail, owner))
                .isInstanceOf(PlanLimitExceededException.class);
        assertThat(messageRepo.findByMessageIdHeaderAndOwner("<over@test.com>", owner)).isEmpty();
    }

    @Test
    void replyToExistingThreadAtFreeCapStillSucceeds() throws Exception {
        // Seed 499 throwaway threads, then a real root we'll reply to (500 total).
        for (int i = 0; i < 499; i++) {
            threadRepo.save(new EmailThread(owner, "seeded " + i, "<seed" + i + "@t>"));
        }
        importService.importMessage(
                plainMessage("<root-at-cap@test.com>", "At cap", "alice@test.com", null, null, "First."),
                owner);

        // Replying joins the existing thread — no new-thread creation, so the cap doesn't apply.
        MimeMessage reply = plainMessage("<reply-at-cap@test.com>", "Re: At cap", "bob@test.com",
                "<root-at-cap@test.com>", null, "Got it.");
        Optional<Message> result = importService.importMessage(reply, owner);

        assertThat(result).isPresent();
        assertThat(result.get().getThread().getMessageCount()).isEqualTo(2);
        assertThat(threadRepo.count()).isEqualTo(500L);
    }

    @Test
    void importStampsConversationKeyAndKeepsItStableAcrossThreadReplies() throws Exception {
        importService.importMessage(
                plainMessage("<ck-root@test.com>", "Topic", "alice@test.com", null, null, "First."),
                owner);
        EmailThread thread = messageRepo.findByMessageIdHeaderAndOwner("<ck-root@test.com>", owner)
                .orElseThrow().getThread();
        String key = thread.getConversationKey();
        assertThat(key).isNotBlank();

        // A reply with the same participant set stays in the same conversation.
        importService.importMessage(
                plainMessage("<ck-reply@test.com>", "Re: Topic", "alice@test.com",
                        "<ck-root@test.com>", null, "Second."),
                owner);

        assertThat(threadRepo.findById(thread.getId()).orElseThrow().getConversationKey())
                .isEqualTo(key);
    }

    private MimeMessage plainMessage(String messageId, String subject, String from,
                                     String inReplyTo, String references, String body)
            throws Exception {
        Session session = Session.getInstance(new Properties());
        MimeMessage msg = new MimeMessage(session);
        if (messageId != null) msg.setHeader("Message-ID", messageId);
        msg.setSubject(subject);
        msg.setFrom(new InternetAddress(from));
        msg.setRecipients(jakarta.mail.Message.RecipientType.TO,
                InternetAddress.parse("recipient@test.com"));
        if (inReplyTo != null) msg.setHeader("In-Reply-To", inReplyTo);
        if (references != null) msg.setHeader("References", references);
        msg.setText(body);
        msg.setSentDate(new Date());
        return msg;
    }
}

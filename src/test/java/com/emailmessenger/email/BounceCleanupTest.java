package com.emailmessenger.email;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class BounceCleanupTest {

    private static final String QMAIL_BODY = """
            Hi. This is the qmail-send program at mx.example.
            I'm afraid I wasn't able to deliver your message to the following addresses.

            <nobody@acme.com>:
            Remote host said: 550 5.1.1 user unknown

            --- Below this line is a copy of the message.

            Message-ID: <cleanup-out@test.com>
            Subject: Hello
            """;

    @Autowired BounceCleanup cleanup;
    @Autowired EmailThreadRepository threadRepo;
    @Autowired MessageRepository messageRepo;
    @Autowired ParticipantRepository participantRepo;
    @Autowired UserRepository userRepo;
    @Autowired EntityManager em;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = userRepo.save(new User("cleanup-owner@test.com", "hash", "Owner"));
    }

    @Test
    void removesStoredBounceConversationsAndMarksTheirOriginals() {
        Message sent = store("Hello", "cleanup-owner@test.com", "Hi there.", null, true);
        Message bounce = store("failure notice", "MAILER-DAEMON@mx.example", QMAIL_BODY, null, false);
        bounce.addAttachment(new Attachment(bounce, "details.txt", "text/plain", 10L, null));
        messageRepo.save(bounce);
        Long bounceThread = bounce.getThread().getId();
        em.flush();

        cleanup.cleanUp();
        em.flush();
        em.clear();

        assertThat(threadRepo.findById(bounceThread)).isEmpty();
        Message original = messageRepo.findById(sent.getId()).orElseThrow();
        assertThat(original.isDeliveryFailed()).isTrue();
        assertThat(original.getDeliveryError()).isEqualTo("Remote host said: 550 5.1.1 user unknown");
        assertThat(threadRepo.findWithBounceSenders()).isEmpty();
    }

    @Test
    void keepsMixedThreadsAndPostmasterMailThatIsNotABounce() {
        Message real = store("Re: Hello", "alice@acme.com", "Thanks!", null, false);
        Message threadedBounce = new Message(real.getThread(), participant("mailer-daemon@mx.example"),
                "Undelivered Mail Returned to Sender", QMAIL_BODY, null, LocalDateTime.now());
        messageRepo.save(threadedBounce);
        real.getThread().addMessage(threadedBounce);
        threadRepo.save(real.getThread());
        Message report = store("Your weekly DMARC report", "postmaster@corp.example", "Attached.", null,
                false);
        em.flush();

        cleanup.cleanUp();
        em.flush();
        em.clear();

        assertThat(threadRepo.findById(real.getThread().getId())).isPresent();
        assertThat(threadRepo.findById(report.getThread().getId())).isPresent();
    }

    private Message store(String subject, String from, String body, String inReplyTo, boolean outbound) {
        EmailThread thread = threadRepo.save(new EmailThread(owner, subject, null));
        Participant sender = participant(from);
        Message m = new Message(thread, sender, subject, body, null, LocalDateTime.now());
        m.setMessageIdHeader(outbound ? "<cleanup-out@test.com>" : null);
        m.setInReplyTo(inReplyTo);
        m.addRecipient(sender, RecipientType.TO);
        if (outbound) {
            m.markOutbound();
        }
        Message saved = messageRepo.save(m);
        thread.addMessage(saved, !outbound);
        threadRepo.save(thread);
        return saved;
    }

    private Participant participant(String email) {
        return participantRepo.findByEmail(email.toLowerCase())
                .orElseGet(() -> participantRepo.save(new Participant(email.toLowerCase(), null)));
    }
}

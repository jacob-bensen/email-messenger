package com.emailmessenger.email;

import com.emailmessenger.domain.DeliveryStatus;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.UserRepository;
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

import java.io.InputStream;
import java.util.Date;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** Delivery state changes driven by imports (docs/API.md §5.6 {@code delivery}). */
@SpringBootTest
@Transactional
@RecordApplicationEvents
class EmailImportDeliveryTest {

    @Autowired EmailImportService importService;
    @Autowired MessageRepository messageRepo;
    @Autowired EmailThreadRepository threadRepo;
    @Autowired UserRepository userRepo;
    @Autowired ApplicationEvents events;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = userRepo.save(new User("owner@test.com", "hash", "Owner"));
    }

    @Test
    void bounceMarksTheAppSentMessageFailedAndIsNotImported() throws Exception {
        Message sent = appSent("<orig-1@conexusmail.com>");
        long threads = threadRepo.count();
        long messages = messageRepo.count();

        assertThat(importService.importMessage(load("failed-report.eml"), owner)).isEmpty();

        assertThat(sent.getDeliveryStatus()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(sent.getDeliveryError()).startsWith("bob@nowhere.example: 550 5.1.1");
        assertThat(threadRepo.count()).isEqualTo(threads);
        assertThat(messageRepo.count()).isEqualTo(messages);
        assertThat(events.stream(DeliveryChangedEvent.class))
                .containsExactly(new DeliveryChangedEvent(owner.getId(),
                        java.util.List.of(sent.getThread().getConversationKey())));
    }

    @Test
    void delayWarningChangesNothingAndIsNotImported() throws Exception {
        Message sent = appSent("<orig-1@conexusmail.com>");
        long messages = messageRepo.count();

        assertThat(importService.importMessage(load("delayed-report.eml"), owner)).isEmpty();

        assertThat(sent.getDeliveryStatus()).isEqualTo(DeliveryStatus.SENT);
        assertThat(messageRepo.count()).isEqualTo(messages);
        assertThat(events.stream(DeliveryChangedEvent.class)).isEmpty();
    }

    @Test
    void bounceOfMailSentFromAnotherClientIsSuppressedWithoutAState() throws Exception {
        Message other = importService.importMessage(
                mail("<orig-1@conexusmail.com>", "owner@test.com"), owner, true).orElseThrow();
        long messages = messageRepo.count();

        assertThat(importService.importMessage(load("failed-report.eml"), owner)).isEmpty();

        assertThat(other.getDeliveryStatus()).isNull();
        assertThat(messageRepo.count()).isEqualTo(messages);
        assertThat(events.stream(DeliveryChangedEvent.class)).isEmpty();
    }

    @Test
    void unmatchedBounceIsStillNotImported() throws Exception {
        long messages = messageRepo.count();

        assertThat(importService.importMessage(load("plain-bounce.eml"), owner)).isEmpty();

        assertThat(messageRepo.count()).isEqualTo(messages);
    }

    @Test
    void sentCopyComingBackMarksDelivered() throws Exception {
        Message sent = appSent("<orig-3@conexusmail.com>");

        assertThat(importService.importMessage(
                mail("<orig-3@conexusmail.com>", "owner@test.com"), owner, true)).isEmpty();

        assertThat(sent.getDeliveryStatus()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(events.stream(DeliveryChangedEvent.class)).hasSize(1);
    }

    @Test
    void failedStaysFailedWhenTheCopyComesBackLater() throws Exception {
        Message sent = appSent("<orig-1@conexusmail.com>");
        importService.importMessage(load("failed-report.eml"), owner);

        importService.importMessage(mail("<orig-1@conexusmail.com>", "owner@test.com"), owner, true);

        assertThat(sent.getDeliveryStatus()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(events.stream(DeliveryChangedEvent.class)).hasSize(1);
    }

    /** A message as the send path records it: outbound with state SENT. */
    private Message appSent(String messageId) throws Exception {
        Message message = importService.importMessage(mail(messageId, "owner@test.com"), owner, true)
                .orElseThrow();
        message.markSent();
        return messageRepo.save(message);
    }

    private static MimeMessage mail(String messageId, String from) throws Exception {
        MimeMessage msg = new MimeMessage(Session.getInstance(new Properties()));
        msg.setHeader("Message-ID", messageId);
        msg.setSubject("Hello");
        msg.setFrom(new InternetAddress(from));
        msg.setRecipients(jakarta.mail.Message.RecipientType.TO, InternetAddress.parse("bob@nowhere.example"));
        msg.setText("Hi Bob");
        msg.setSentDate(new Date());
        return msg;
    }

    private static MimeMessage load(String name) throws Exception {
        try (InputStream in = EmailImportDeliveryTest.class.getResourceAsStream("/dsn/" + name)) {
            return new MimeMessage(Session.getInstance(new Properties()), in);
        }
    }
}

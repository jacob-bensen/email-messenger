package com.emailmessenger.email;

import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.UserRepository;
import jakarta.activation.DataHandler;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
@RecordApplicationEvents
class DeliveryReportServiceTest {

    @Autowired EmailImportService importService;
    @Autowired MessageRepository messageRepo;
    @Autowired EmailThreadRepository threadRepo;
    @Autowired UserRepository userRepo;
    @Autowired ApplicationEvents events;

    private final Session session = Session.getInstance(new Properties());
    private User owner;

    @BeforeEach
    void setUp() {
        owner = userRepo.save(new User("dsn-owner@test.com", "hash", "Owner"));
    }

    @Test
    void aBounceMarksTheSentMessageFailedAndIsNotImported() throws Exception {
        Message sent = importService.importMessage(
                plain("<out1@test.com>", "dsn-owner@test.com", "bob@acme.com", "Lunch?"), owner, true).orElseThrow();
        long threadsBefore = threadRepo.count();

        var result = importService.importMessage(
                bounce("<out1@test.com>", "failed", "smtp; 550 5.1.1 User unknown", true), owner);

        assertThat(result).isEmpty();
        assertThat(threadRepo.count()).isEqualTo(threadsBefore);
        Message reloaded = messageRepo.findById(sent.getId()).orElseThrow();
        assertThat(reloaded.isDeliveryFailed()).isTrue();
        assertThat(reloaded.getDeliveryError()).isEqualTo("bob@acme.com: 550 5.1.1 User unknown");
        assertThat(events.stream(DeliveryFailedEvent.class)).singleElement().satisfies(e -> {
            assertThat(e.userId()).isEqualTo(owner.getId());
            assertThat(e.conversationKeys()).containsExactly(sent.getThread().getConversationKey());
        });
    }

    @Test
    void returnedHeadersOnlyAreEnoughAndASecondBounceChangesNothing() throws Exception {
        Message sent = importService.importMessage(
                plain("<out2@test.com>", "dsn-owner@test.com", "bob@acme.com", "Hi"), owner, true).orElseThrow();

        importService.importMessage(bounce("<out2@test.com>", "failed", null, false), owner);
        importService.importMessage(bounce("<out2@test.com>", "failed", "smtp; 554 later", false), owner);

        Message reloaded = messageRepo.findById(sent.getId()).orElseThrow();
        assertThat(reloaded.getDeliveryError()).isEqualTo("bob@acme.com: 5.1.1");
        assertThat(events.stream(DeliveryFailedEvent.class)).hasSize(1);
    }

    @Test
    void delayedAndUnmatchedReportsAreDroppedSilently() throws Exception {
        Message sent = importService.importMessage(
                plain("<out3@test.com>", "dsn-owner@test.com", "bob@acme.com", "Hi"), owner, true).orElseThrow();
        long threadsBefore = threadRepo.count();

        assertThat(importService.importMessage(bounce("<out3@test.com>", "delayed", null, true), owner)).isEmpty();
        assertThat(importService.importMessage(bounce("<nobody@test.com>", "failed", null, true), owner)).isEmpty();

        assertThat(threadRepo.count()).isEqualTo(threadsBefore);
        assertThat(messageRepo.findById(sent.getId()).orElseThrow().isDeliveryFailed()).isFalse();
        assertThat(events.stream(DeliveryFailedEvent.class)).isEmpty();
    }

    @Test
    void aBounceNeverMarksReceivedMail() throws Exception {
        Message received = importService.importMessage(
                plain("<in1@test.com>", "bob@acme.com", "dsn-owner@test.com", "Hi"), owner).orElseThrow();

        importService.importMessage(bounce("<in1@test.com>", "failed", null, true), owner);

        assertThat(messageRepo.findById(received.getId()).orElseThrow().isDeliveryFailed()).isFalse();
    }

    @Test
    void anotherUsersBounceDoesNotTouchThisUsersMessage() throws Exception {
        Message sent = importService.importMessage(
                plain("<out4@test.com>", "dsn-owner@test.com", "bob@acme.com", "Hi"), owner, true).orElseThrow();
        User other = userRepo.save(new User("other@test.com", "hash", "Other"));

        importService.importMessage(bounce("<out4@test.com>", "failed", null, true), other);

        assertThat(messageRepo.findById(sent.getId()).orElseThrow().isDeliveryFailed()).isFalse();
    }

    @Test
    void sentFolderImportsAreNeverTreatedAsBounces() throws Exception {
        var result = importService.importMessage(bounce("<x@test.com>", "failed", null, true), owner, true);

        assertThat(result).isPresent();
    }

    private MimeMessage plain(String messageId, String from, String to, String body) throws Exception {
        MimeMessage msg = new MimeMessage(session);
        msg.setHeader("Message-ID", messageId);
        msg.setSubject("Lunch");
        msg.setFrom(new InternetAddress(from));
        msg.setRecipients(jakarta.mail.Message.RecipientType.TO, InternetAddress.parse(to));
        msg.setText(body);
        msg.setSentDate(new Date());
        msg.saveChanges();
        msg.setHeader("Message-ID", messageId);
        return msg;
    }

    /** A Postfix-style RFC 3464 bounce for the mail {@code originalId}. */
    private MimeMessage bounce(String originalId, String action, String diagnostic, boolean fullMessage)
            throws Exception {
        MimeMultipart report = new MimeMultipart("report; report-type=delivery-status");

        MimeBodyPart human = new MimeBodyPart();
        human.setText("I'm sorry to have to inform you that your message could not be delivered.");
        report.addBodyPart(human);

        String status = "Reporting-MTA: dns; mx.acme.com\r\n\r\n"
                + "Final-Recipient: rfc822; bob@acme.com\r\n"
                + "Action: " + action + "\r\n"
                + "Status: " + ("failed".equals(action) ? "5.1.1" : "4.4.1") + "\r\n"
                + (diagnostic == null ? "" : "Diagnostic-Code: " + diagnostic + "\r\n");
        MimeBodyPart statusPart = new MimeBodyPart();
        statusPart.setDataHandler(new DataHandler(new ByteArrayDataSource(status, "message/delivery-status")));
        statusPart.setHeader("Content-Type", "message/delivery-status");
        report.addBodyPart(statusPart);

        String returned = "Message-ID: " + originalId + "\r\nFrom: dsn-owner@test.com\r\n"
                + "To: bob@acme.com\r\nSubject: Lunch\r\n\r\n" + (fullMessage ? "Lunch?\r\n" : "");
        MimeBodyPart returnedPart = new MimeBodyPart();
        String type = fullMessage ? "message/rfc822" : "text/rfc822-headers";
        returnedPart.setDataHandler(new DataHandler(new ByteArrayDataSource(returned, type)));
        returnedPart.setHeader("Content-Type", type);
        report.addBodyPart(returnedPart);

        MimeMessage msg = new MimeMessage(session);
        msg.setFrom(new InternetAddress("MAILER-DAEMON@mx.acme.com", "Mail Delivery System"));
        msg.setRecipients(jakarta.mail.Message.RecipientType.TO, InternetAddress.parse("dsn-owner@test.com"));
        msg.setSubject("Undelivered Mail Returned to Sender");
        msg.setContent(report);
        msg.setSentDate(new Date());
        msg.saveChanges();
        // Round-trip through bytes so parts read as they would from IMAP.
        var out = new java.io.ByteArrayOutputStream();
        msg.writeTo(out);
        return new MimeMessage(session, new java.io.ByteArrayInputStream(out.toByteArray()));
    }
}

package com.emailmessenger.email;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.UserRepository;
import com.emailmessenger.service.AttachmentStorage;
import jakarta.activation.DataHandler;
import jakarta.mail.Session;
import jakarta.mail.util.ByteArrayDataSource;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "attachments.max-stored-bytes=16")
@Transactional
class EmailImportAttachmentsTest {

    @Autowired EmailImportService importService;
    @Autowired AttachmentStorage storage;
    @Autowired UserRepository users;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = users.save(new User("att-owner@test.com", "hash", "Owner"));
    }

    @Test
    void keepsBytesUpToTheCapAndMetadataOnlyBeyondIt() throws Exception {
        byte[] small = "hello, world".getBytes(StandardCharsets.UTF_8);
        byte[] big = "this file is longer than sixteen bytes".getBytes(StandardCharsets.UTF_8);

        Message message = importService.importMessage(
                withAttachments("<att1@test.com>", List.of(
                        part("notes.txt", "text/plain", small),
                        part("big.bin", "application/octet-stream", big))), owner).orElseThrow();

        List<Attachment> attachments = message.getAttachments();
        assertThat(attachments).extracting(Attachment::getFilename).containsExactly("notes.txt", "big.bin");
        Attachment kept = attachments.get(0);
        Attachment dropped = attachments.get(1);
        assertThat(kept.isDownloadable()).isTrue();
        assertThat(kept.getSizeBytes()).isEqualTo(small.length);
        assertThat(dropped.isDownloadable()).isFalse();

        assertThat(storage.find(owner, kept.getId()))
                .isInstanceOfSatisfying(AttachmentStorage.Download.Found.class, f -> {
                    assertThat(f.content()).isEqualTo(small);
                    assertThat(f.filename()).isEqualTo("notes.txt");
                    assertThat(f.mimeType()).isEqualTo("text/plain");
                });
        assertThat(storage.find(owner, dropped.getId())).isInstanceOf(AttachmentStorage.Download.NotStored.class);
    }

    @Test
    void anotherUsersAttachmentIsNotFound() throws Exception {
        Message message = importService.importMessage(
                withAttachments("<att2@test.com>", List.of(part("a.txt", "text/plain", new byte[]{1, 2}))),
                owner).orElseThrow();
        User stranger = users.save(new User("stranger@test.com", "hash", "Stranger"));

        assertThat(storage.find(stranger, message.getAttachments().get(0).getId()))
                .isInstanceOf(AttachmentStorage.Download.NotFound.class);
        assertThat(storage.find(owner, 999_999L)).isInstanceOf(AttachmentStorage.Download.NotFound.class);
    }

    private static MimeBodyPart part(String filename, String mimeType, byte[] content) throws Exception {
        MimeBodyPart part = new MimeBodyPart();
        part.setDataHandler(new DataHandler(new ByteArrayDataSource(content, mimeType)));
        part.setFileName(filename);
        part.setDisposition(MimeBodyPart.ATTACHMENT);
        return part;
    }

    private static MimeMessage withAttachments(String messageId, List<MimeBodyPart> files) throws Exception {
        MimeMessage msg = new MimeMessage(Session.getInstance(new Properties()));
        msg.setHeader("Message-ID", messageId);
        msg.setSubject("Files");
        msg.setFrom(new InternetAddress("alice@test.com"));
        msg.setRecipients(jakarta.mail.Message.RecipientType.TO, InternetAddress.parse("att-owner@test.com"));
        MimeMultipart mixed = new MimeMultipart("mixed");
        MimeBodyPart text = new MimeBodyPart();
        text.setText("See attached.");
        mixed.addBodyPart(text);
        for (MimeBodyPart f : files) {
            mixed.addBodyPart(f);
        }
        msg.setContent(mixed);
        msg.setSentDate(new Date());
        msg.saveChanges();
        msg.setHeader("Message-ID", messageId);
        // Re-parse the wire bytes, as an IMAP fetch would deliver them.
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        msg.writeTo(wire);
        return new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(wire.toByteArray()));
    }
}

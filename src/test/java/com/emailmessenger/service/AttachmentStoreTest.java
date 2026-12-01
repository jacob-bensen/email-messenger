package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.EmailImportService;
import com.emailmessenger.repository.UserRepository;
import jakarta.activation.DataHandler;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
public class AttachmentStoreTest {

    @Autowired EmailImportService importService;
    @Autowired AttachmentStore store;
    @Autowired UserRepository users;

    @Test
    void importedAttachmentBytesAreStoredAndServedOnlyToTheirOwner() throws Exception {
        User owner = users.save(new User("store-owner@test.com", "hash", "Owner"));
        User stranger = users.save(new User("stranger@test.com", "hash", "Stranger"));
        byte[] pdf = "%PDF-1.4 fake".getBytes();

        Message message = importService.importMessage(
                withAttachment("<att1@test.com>", "menu.pdf", "application/pdf", pdf), owner).orElseThrow();

        Attachment attachment = message.getAttachments().get(0);
        assertThat(attachment.isStored()).isTrue();
        assertThat(attachment.getSizeBytes()).isEqualTo(pdf.length);

        AttachmentDownload download = store.download(owner, attachment.getId()).orElseThrow();
        assertThat(download.filename()).isEqualTo("menu.pdf");
        assertThat(download.mimeType()).isEqualTo("application/pdf");
        assertThat(download.content()).isEqualTo(pdf);

        assertThat(store.download(stranger, attachment.getId())).isEmpty();
        assertThat(store.download(owner, attachment.getId() + 999)).isEmpty();
    }

    @Test
    void attachmentsOverTheCapKeepMetadataOnly() throws Exception {
        User owner = users.save(new User("big-owner@test.com", "hash", "Owner"));
        byte[] huge = new byte[AttachmentStore.MAX_STORED_BYTES + 1];

        Message message = importService.importMessage(
                withAttachment("<att2@test.com>", "video.bin", "application/octet-stream", huge), owner)
                .orElseThrow();

        Attachment attachment = message.getAttachments().get(0);
        assertThat(attachment.isStored()).isFalse();
        assertThat(attachment.getFilename()).isEqualTo("video.bin");
        assertThat(store.download(owner, attachment.getId())).isEmpty();
    }

    public static MimeMessage withAttachment(String messageId, String filename, String mimeType, byte[] content)
            throws Exception {
        MimeMessage msg = new MimeMessage(Session.getInstance(new Properties()));
        msg.setHeader("Message-ID", messageId);
        msg.setSubject("Files");
        msg.setFrom(new InternetAddress("sender@acme.com"));
        msg.setRecipients(jakarta.mail.Message.RecipientType.TO, InternetAddress.parse("recipient@test.com"));
        MimeBodyPart text = new MimeBodyPart();
        text.setText("See attached.");
        MimeBodyPart file = new MimeBodyPart();
        file.setDataHandler(new DataHandler(new ByteArrayDataSource(content, mimeType)));
        file.setFileName(filename);
        file.setDisposition(MimeBodyPart.ATTACHMENT);
        msg.setContent(new MimeMultipart(text, file));
        msg.setSentDate(new Date());
        msg.saveChanges();
        return msg;
    }
}

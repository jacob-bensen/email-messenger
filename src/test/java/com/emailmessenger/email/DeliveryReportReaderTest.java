package com.emailmessenger.email;

import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class DeliveryReportReaderTest {

    private final DeliveryReportReader reader = new DeliveryReportReader();

    @Test
    void readsFailedRecipientAndOriginalMessageIdFromRfc3464Report() throws Exception {
        var report = reader.read(load("failed-report.eml")).orElseThrow();

        assertThat(report.failed()).isTrue();
        assertThat(report.originalMessageIds()).containsExactly("<orig-1@conexusmail.com>");
        assertThat(report.error()).isEqualTo(
                "bob@nowhere.example: 550 5.1.1 The email account that you tried to reach does not exist");
    }

    @Test
    void delayWarningIsAReportButNotAFailure() throws Exception {
        var report = reader.read(load("delayed-report.eml")).orElseThrow();

        assertThat(report.failed()).isFalse();
        assertThat(report.error()).isNull();
    }

    @Test
    void plainMailerDaemonBounceFallsBackToInReplyTo() throws Exception {
        var report = reader.read(load("plain-bounce.eml")).orElseThrow();

        assertThat(report.failed()).isTrue();
        assertThat(report.originalMessageIds()).containsExactly("<orig-2@conexusmail.com>");
        assertThat(report.error()).isNull();
    }

    @Test
    void ordinaryMailIsNotAReport() throws Exception {
        MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()));
        mail.setFrom(new InternetAddress("ada@acme.com"));
        mail.setSubject("Delivery of the sofa");
        mail.setText("It arrives Tuesday.");
        mail.saveChanges();

        assertThat(reader.read(mail)).isEmpty();
    }

    @Test
    void errorIsCappedAt300Chars() throws Exception {
        String raw = new String(DeliveryReportReaderTest.class
                .getResourceAsStream("/dsn/failed-report.eml").readAllBytes())
                .replace("does not exist", "x".repeat(400));
        MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()),
                new java.io.ByteArrayInputStream(raw.getBytes()));

        var report = reader.read(mail).orElseThrow();

        assertThat(report.error()).hasSize(DeliveryReportReader.MAX_ERROR_LENGTH)
                .startsWith("bob@nowhere.example: 550 5.1.1");
    }

    private static MimeMessage load(String name) throws Exception {
        try (InputStream in = DeliveryReportReaderTest.class.getResourceAsStream("/dsn/" + name)) {
            return new MimeMessage(Session.getInstance(new Properties()), in);
        }
    }
}

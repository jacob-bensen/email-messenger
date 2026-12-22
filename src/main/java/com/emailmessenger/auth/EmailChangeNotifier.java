package com.emailmessenger.auth;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells the previous address that an account no longer uses it, so someone
 * who got into the account cannot move it away unseen. Sent once the change
 * has committed. The new address is not named: the previous mailbox may be
 * the reason its owner moved.
 */
@Component
class EmailChangeNotifier {

    private static final Logger log = LoggerFactory.getLogger(EmailChangeNotifier.class);

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:noreply@conexusmail.com}")
    private String fromAddress = "noreply@conexusmail.com";

    EmailChangeNotifier(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onEmailChanged(EmailAddressChanged event) {
        try {
            mailSender.send(compose(event));
        } catch (MailException e) {
            log.warn("Email-change notice failed for user id={}: {}", event.userId(), e.getMessage());
        }
    }

    private MimeMessage compose(EmailAddressChanged event) {
        MimeMessage mime = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(mime, false, "UTF-8");
            helper.setFrom(fromAddress);
            helper.setTo(event.previousEmail());
            helper.setSubject("Your ConexusMail email address was changed");
            helper.setText(body(event), false);
        } catch (MessagingException e) {
            throw new MailPreparationException("Could not compose email-change notice", e);
        }
        return mime;
    }

    private static String body(EmailAddressChanged event) {
        String greeting = event.displayName() != null && !event.displayName().isBlank()
                ? event.displayName().trim() : "there";
        return "Hi " + greeting + ",\n\n"
                + "The ConexusMail account that used " + event.previousEmail()
                + " now signs in with a different email address. This address no "
                + "longer works for signing in.\n\n"
                + "If you made this change, there is nothing to do.\n\n"
                + "If you didn't, someone else knows your password. Contact "
                + "support@conexusmail.com, and change that password anywhere else "
                + "you use it.\n";
    }
}

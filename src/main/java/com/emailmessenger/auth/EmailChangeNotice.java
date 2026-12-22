package com.emailmessenger.auth;

import com.emailmessenger.web.SiteProperties;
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
 * Tells the old address that the account's sign-in email was changed
 * (docs/API.md §5.21), so a takeover from a hijacked session is not silent.
 * Sent only once the change is committed. It leaves the new address out: the
 * old mailbox may no longer be the user's.
 */
@Component
class EmailChangeNotice {

    private static final Logger log = LoggerFactory.getLogger(EmailChangeNotice.class);

    private final JavaMailSender mailSender;
    private final SiteProperties site;

    @Value("${spring.mail.username:noreply@conexusmail.com}")
    private String fromAddress = "noreply@conexusmail.com";

    EmailChangeNotice(JavaMailSender mailSender, SiteProperties site) {
        this.mailSender = mailSender;
        this.site = site;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onEmailChanged(EmailAddressChangedEvent event) {
        try {
            mailSender.send(compose(event));
        } catch (MailException e) {
            log.warn("Email-change notice failed for user id={}: {}", event.userId(), e.getMessage());
        }
    }

    private MimeMessage compose(EmailAddressChangedEvent event) {
        MimeMessage mime = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(mime, false, "UTF-8");
            helper.setFrom(fromAddress);
            helper.setTo(event.previousEmail());
            helper.setSubject("Your ConexusMail sign-in email was changed");
            helper.setText(body(event), false);
        } catch (MessagingException e) {
            throw new MailPreparationException("Could not compose email-change notice", e);
        }
        return mime;
    }

    private String body(EmailAddressChangedEvent event) {
        String name = event.displayName();
        String greeting = name != null && !name.isBlank() ? name.trim() : "there";
        return "Hi " + greeting + ",\n\n"
                + "The email address used to sign in to your ConexusMail account was just "
                + "changed. This address (" + event.previousEmail() + ") no longer signs in.\n\n"
                + "If you made this change, there is nothing to do.\n\n"
                + "If you didn't, someone else may have access to your account. Where you are "
                + "still signed in, open the account page and check your signed-in devices:\n\n"
                + site.getBaseUrl() + "/account\n";
    }
}

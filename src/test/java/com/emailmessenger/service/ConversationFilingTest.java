package com.emailmessenger.service;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.EmailImportService;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.UserRepository;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class ConversationFilingTest {

    @Autowired ConversationFiling filing;
    @Autowired EmailImportService imports;
    @Autowired EmailThreadRepository threads;
    @Autowired UserRepository users;

    private User owner;
    private String key;
    private int mails;

    @BeforeEach
    void setUp() throws Exception {
        owner = users.save(new User("filing@example.com", "h", null));
        key = mail("ada@acme.com", null, false).getThread().getConversationKey();
        mail("ada@acme.com", null, false);
    }

    @Test
    void newMailBringsAnArchivedConversationBack() throws Exception {
        filing.set(owner, key, true, null);
        assertThat(all()).hasSize(2).allMatch(EmailThread::isArchived);

        mail("ada@acme.com", null, false);

        assertThat(all()).hasSize(3).noneMatch(EmailThread::isArchived);
    }

    @Test
    void ownMailBringsItBackToo() throws Exception {
        filing.set(owner, key, true, null);
        mail("filing@example.com", "ada@acme.com", true);
        assertThat(all()).hasSize(3).noneMatch(EmailThread::isArchived);
    }

    @Test
    void aMutedConversationStaysMutedAndArchived() throws Exception {
        filing.set(owner, key, true, true);

        mail("ada@acme.com", null, false);

        assertThat(all()).hasSize(3).allMatch(EmailThread::isMuted).allMatch(EmailThread::isArchived);
    }

    @Test
    void aMutedConversationThatIsNotArchivedStaysInTheList() throws Exception {
        filing.set(owner, key, null, true);
        mail("ada@acme.com", null, false);
        assertThat(all()).hasSize(3).allMatch(EmailThread::isMuted).noneMatch(EmailThread::isArchived);
    }

    @Test
    void eachPartIsSetOnItsOwnAndNeverForAnotherOwner() {
        filing.set(owner, key, true, true);
        filing.set(owner, key, null, false);
        assertThat(all()).allMatch(EmailThread::isArchived).noneMatch(EmailThread::isMuted);

        User other = users.save(new User("filing-other@example.com", "h", null));
        assertThat(filing.set(other, key, false, null)).isFalse();
        assertThat(all()).allMatch(EmailThread::isArchived);
    }

    private List<EmailThread> all() {
        return threads.findThreadsByConversationKey(owner, key);
    }

    private Message mail(String from, String to, boolean outbound) throws Exception {
        MimeMessage mail = new MimeMessage((Session) null);
        mail.setFrom(from);
        mail.setRecipients(jakarta.mail.Message.RecipientType.TO, to == null ? "filing@example.com" : to);
        mail.setSubject("Subject " + ++mails);
        mail.setText("Hello");
        mail.saveChanges();
        mail.setHeader("Message-ID", "<filing-" + mails + "@acme.com>");
        return imports.importMessage(mail, owner, outbound).orElseThrow();
    }
}

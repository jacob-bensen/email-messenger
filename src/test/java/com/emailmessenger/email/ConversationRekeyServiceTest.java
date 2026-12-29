package com.emailmessenger.email;

import com.emailmessenger.auth.AccountService;
import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.MailAccount;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.ConversationsRekeyedEvent.Move;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.service.ConversationKeyService;
import jakarta.mail.Message.RecipientType;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

/** docs/API.md §4 Conversation key (re-keying) and §5.24 {@code conversations-rekeyed}. */
@SpringBootTest
@Transactional
@RecordApplicationEvents
class ConversationRekeyServiceTest {

    private static final String ME = "me@example.com";
    private static final String WORK = "me@work.example";
    private static final String ADA = "ada@acme.com";

    @Autowired ApplicationEvents events;
    @Autowired ConversationRekeyService rekeyService;
    @Autowired ConversationRekeyAtStartup atStartup;
    @Autowired ConversationKeyService keys;
    @Autowired EmailImportService importer;
    @Autowired MailAccountService mailAccounts;
    @Autowired AccountService accounts;
    @Autowired UserService users;
    @Autowired EmailThreadRepository threads;
    @Autowired EntityManager em;
    @MockitoBean ImapClient imapClient;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = users.register(ME, "correct-horse", "Me");
        when(imapClient.fetchRecentInbox(any(), anyInt())).thenReturn(List.of());
    }

    @Test
    void connectingAMailboxMergesTheConversationsItsAddressSplit() throws Exception {
        Long direct = importMail("<1@t>", ADA, ME);
        Long viaWork = importMail("<2@t>", ADA, ME, WORK);
        Long other = importMail("<3@t>", "bob@acme.com", ME);
        assertThat(key(viaWork)).isEqualTo(keyOf(ADA, WORK)).isNotEqualTo(key(direct));
        LocalDateTime updated = thread(viaWork).getUpdatedAt();

        connect(WORK);

        assertThat(key(viaWork)).isEqualTo(keyOf(ADA)).isEqualTo(key(direct));
        assertThat(key(other)).isEqualTo(keyOf("bob@acme.com"));
        assertThat(thread(viaWork).getUpdatedAt()).as("list order is untouched").isEqualTo(updated);
        assertThat(rekeyed()).containsExactly(new ConversationsRekeyedEvent(owner.getId(),
                List.of(new Move(keyOf(ADA, WORK), keyOf(ADA))), List.of(keyOf(ADA))));
    }

    @Test
    void removingAMailboxSplitsAndKeepsTheKeyThatStillExists() throws Exception {
        MailAccount work = connect(WORK);
        Long direct = importMail("<1@t>", ADA, ME);
        Long viaWork = importMail("<2@t>", ADA, WORK);
        assertThat(key(viaWork)).isEqualTo(key(direct));

        assertThat(mailAccounts.delete(owner, work.getId())).isTrue();

        assertThat(key(direct)).isEqualTo(keyOf(ADA));
        assertThat(key(viaWork)).isEqualTo(keyOf(ADA, WORK));
        ConversationsRekeyedEvent event = rekeyed().getFirst();
        assertThat(event.moved()).as("the old key is still a conversation").isEmpty();
        assertThat(event.conversationKeys())
                .containsExactlyInAnyOrder(keyOf(ADA), keyOf(ADA, WORK)).isSorted();
    }

    @Test
    void changingTheAccountEmailRekeysToo() throws Exception {
        Long thread = importMail("<1@t>", ADA, "me@new.example");

        assertThat(accounts.changeEmail(owner, "correct-horse", "me@new.example"))
                .isEqualTo(AccountService.EmailChangeOutcome.OK);

        assertThat(key(thread)).isEqualTo(keyOf(ADA));
        assertThat(rekeyed()).hasSize(1);
    }

    @Test
    void aSplitFollowsTheMostRecentlyActiveThread() throws Exception {
        // One stale key over two threads that belong to different people.
        Long older = importMail("<1@t>", ADA, ME);
        Long newer = importMail("<2@t>", "bob@acme.com", ME);
        em.flush();
        setKeyAndUpdatedAt(older, "stale", LocalDateTime.of(2026, 1, 1, 0, 0));
        setKeyAndUpdatedAt(newer, "stale", LocalDateTime.of(2026, 1, 2, 0, 0));

        assertThat(rekeyService.rekey(owner)).isEqualTo(2);

        assertThat(rekeyed().getFirst().moved())
                .containsExactly(new Move("stale", keyOf("bob@acme.com")));
    }

    @Test
    void nothingToChangeWritesAndPublishesNothing() throws Exception {
        importMail("<1@t>", ADA, ME);

        assertThat(rekeyService.rekey(owner)).isZero();
        connect("me@unrelated.example");

        assertThat(rekeyed()).isEmpty();
    }

    @Test
    void bccRecipientsStayOutOfTheKeyAndOtherOwnersAreUntouched() throws Exception {
        User someoneElse = users.register("eve@example.com", "correct-horse", "Eve");
        Long theirs = importer.importMessage(mail("<1@t>", ADA, "eve@example.com", WORK), someoneElse)
                .orElseThrow().getThread().getId();
        MimeMessage withBcc = mail("<2@t>", ADA, ME, WORK);
        withBcc.setRecipients(RecipientType.BCC, "hidden@acme.com");
        withBcc.saveChanges();
        Long mine = importer.importMessage(withBcc, owner).orElseThrow().getThread().getId();

        connect(WORK);

        assertThat(key(mine)).isEqualTo(keyOf(ADA));
        assertThat(key(theirs)).isEqualTo(keyOf(ADA, WORK));
    }

    @Test
    void startupFillsMissingAndRepairsStaleKeys() throws Exception {
        Long missing = importMail("<1@t>", ADA, ME);
        Long stale = importMail("<2@t>", "bob@acme.com", ME);
        em.flush();
        setKeyAndUpdatedAt(missing, null, LocalDateTime.of(2026, 1, 1, 0, 0));
        setKeyAndUpdatedAt(stale, "stale", LocalDateTime.of(2026, 1, 1, 0, 0));

        atStartup.rekeyAll();

        assertThat(key(missing)).isEqualTo(keyOf(ADA));
        assertThat(key(stale)).isEqualTo(keyOf("bob@acme.com"));
        assertThat(rekeyed().getFirst().moved())
                .as("a missing key was nobody's to follow")
                .containsExactly(new Move("stale", keyOf("bob@acme.com")));
    }

    private MailAccount connect(String address) {
        return mailAccounts.connect(owner, "imap.example.com", 993, true, address, "secret");
    }

    private List<ConversationsRekeyedEvent> rekeyed() {
        return events.stream(ConversationsRekeyedEvent.class).toList();
    }

    private String keyOf(String... people) {
        return keys.keyFor(List.of(people), Set.of(ME));
    }

    private EmailThread thread(Long id) {
        em.flush();
        em.clear(); // the re-key is a bulk update
        return threads.findById(id).orElseThrow();
    }

    private String key(Long id) {
        return thread(id).getConversationKey();
    }

    private void setKeyAndUpdatedAt(Long id, String key, LocalDateTime updatedAt) {
        em.createQuery("UPDATE EmailThread t SET t.conversationKey = :key, t.updatedAt = :at WHERE t.id = :id")
                .setParameter("key", key).setParameter("at", updatedAt).setParameter("id", id).executeUpdate();
    }

    private Long importMail(String id, String from, String... to) throws Exception {
        return importer.importMessage(mail(id, from, to), owner).orElseThrow().getThread().getId();
    }

    private static MimeMessage mail(String id, String from, String... to) throws Exception {
        MimeMessage mime = new MimeMessage(Session.getInstance(new Properties())) {
            @Override
            protected void updateMessageID() throws jakarta.mail.MessagingException {
                setHeader("Message-ID", id);
            }
        };
        mime.setSubject("Subject " + id);
        mime.setFrom(new InternetAddress(from));
        mime.setRecipients(RecipientType.TO, String.join(",", to));
        mime.setSentDate(new Date());
        mime.setText("Hello " + id);
        mime.saveChanges();
        return mime;
    }
}

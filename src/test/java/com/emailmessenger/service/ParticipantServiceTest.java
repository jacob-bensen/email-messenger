package com.emailmessenger.service;

import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class ParticipantServiceTest {

    private static final LocalDateTime DAY1 = LocalDateTime.of(2026, 1, 1, 9, 0);
    private static final LocalDateTime DAY2 = DAY1.plusDays(1);
    private static final String SIGNED = "Hi.\n-- \nAda Lovelace\nHead of Research";

    @Autowired ParticipantService service;
    @Autowired ParticipantRepository participants;
    @Autowired UserRepository users;
    @Autowired EmailThreadRepository threads;
    @Autowired MessageRepository messages;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = users.save(new User("names-a@example.com", "h", null));
    }

    @Test
    void oneUsersNameForSomebodyNeverReachesAnother() {
        User other = users.save(new User("names-b@example.com", "h", null));
        service.recipient(other, "ada@acme.com", "Mum");

        assertThat(service.sender(owner, "ada@acme.com", null, DAY1).getDisplayName()).isNull();
        service.sender(owner, "ada@acme.com", "Ada Lovelace", DAY1);

        assertThat(participants.findByOwnerAndEmail(other, "ada@acme.com").orElseThrow().getDisplayName())
                .isEqualTo("Mum");
    }

    @Test
    void theirOwnNewestMailNamesThem() {
        service.recipient(owner, "ada@acme.com", "ada work");
        Participant ada = service.sender(owner, "ada@acme.com", "Ada Byron", DAY1);
        assertThat(ada.getDisplayName()).isEqualTo("Ada Byron");

        service.sender(owner, "ada@acme.com", "Ada Lovelace", DAY2);
        service.sender(owner, "ada@acme.com", "Ada Byron", DAY1);
        service.sender(owner, "ada@acme.com", null, DAY2.plusDays(1));
        service.recipient(owner, "ada@acme.com", "ada work");

        assertThat(ada.getDisplayName()).isEqualTo("Ada Lovelace");
    }

    @Test
    void aNameThatOnlyRepeatsTheAddressIsNoName() {
        assertThat(service.recipient(owner, "ada@acme.com", "'Ada@Acme.com'").getDisplayName()).isNull();
        assertThat(service.sender(owner, "ada@acme.com", " ", DAY1).getDisplayName()).isNull();
    }

    @Test
    void aNamelessSenderIsNamedFromTheirSignatureUntilMailNamesThem() {
        Participant ada = service.sender(owner, "ada@acme.com", null, DAY1);
        service.nameFromSignature(inbound(ada, "No signature here.", DAY1));
        assertThat(ada.isNamedByMail()).isFalse();

        service.nameFromSignature(inbound(ada, SIGNED, DAY2));
        assertThat(ada.getDisplayName()).isEqualTo("Ada Lovelace");
        assertThat(ada.isNamedFromSignature()).isTrue();

        service.recipient(owner, "ada@acme.com", "Countess Ada");
        assertThat(ada.getDisplayName()).isEqualTo("Countess Ada");
        assertThat(ada.isNamedFromSignature()).isFalse();
        service.nameFromSignature(inbound(ada, SIGNED, DAY2));
        assertThat(ada.getDisplayName()).isEqualTo("Countess Ada");
    }

    @Test
    void theBackfillSearchesEachNamelessContactOnce() {
        while (service.backfillBatch(200) > 0) { /* rows other tests committed */ }
        Participant ada = participants.save(new Participant(owner, "ada@acme.com", null));
        Participant bob = participants.save(new Participant(owner, "bob@acme.com", null));
        Participant eve = participants.save(new Participant(owner, "eve@acme.com", "Eve"));
        inbound(ada, SIGNED, DAY1);
        inbound(ada, "Unsigned.", DAY2);
        inbound(bob, "Unsigned.", DAY2);

        assertThat(service.backfillBatch(200)).isEqualTo(2);
        assertThat(service.backfillBatch(200)).isZero();

        assertThat(ada.getDisplayName()).isEqualTo("Ada Lovelace");
        assertThat(bob.isNamedByMail()).isFalse();
        assertThat(eve.getDisplayName()).isEqualTo("Eve");
    }

    private Message inbound(Participant sender, String body, LocalDateTime sentAt) {
        EmailThread thread = threads.save(new EmailThread(owner, "s", null));
        return messages.save(new Message(thread, sender, "s", body, null, sentAt));
    }

    @Test
    void theOwnersOwnNameWinsOverMailUntilCleared() {
        Participant ada = service.sender(owner, "ada@acme.com", "Ada Byron", DAY1);

        service.rename(owner, " Ada@Acme.com ", "  Countess \n Ada ");
        assertThat(ada.getDisplayName()).isEqualTo("Countess Ada");
        assertThat(ada.initials()).isEqualTo("CA");

        service.sender(owner, "ada@acme.com", "Ada Lovelace", DAY2);
        assertThat(ada.getDisplayName()).isEqualTo("Countess Ada");
        assertThat(ada.getMailName()).isEqualTo("Ada Lovelace");

        service.rename(owner, "ada@acme.com", " ");
        assertThat(ada.isRenamed()).isFalse();
        assertThat(ada.getDisplayName()).isEqualTo("Ada Lovelace");
    }

    @Test
    void aRenamedContactWithoutAMailNameIsStillNamedFromTheirSignature() {
        Participant ada = service.sender(owner, "ada@acme.com", null, DAY1);
        service.rename(owner, "ada@acme.com", "Countess");

        service.nameFromSignature(inbound(ada, SIGNED, DAY2));

        assertThat(ada.getDisplayName()).isEqualTo("Countess");
        assertThat(ada.getMailName()).isEqualTo("Ada Lovelace");
    }

    @Test
    void onlyTheOwnersContactsCanBeRenamedAndNotTheirOwnAddress() {
        User other = users.save(new User("names-b@example.com", "h", null));
        Participant theirs = service.sender(other, "ada@acme.com", "Ada", DAY1);
        service.recipient(owner, owner.getEmail(), "Me");

        assertThatThrownBy(() -> service.rename(owner, "ada@acme.com", "X"))
                .isInstanceOf(ParticipantService.UnknownContactException.class);
        assertThatThrownBy(() -> service.rename(owner, owner.getEmail(), "X"))
                .isInstanceOf(ParticipantService.UnknownContactException.class);
        assertThat(theirs.getDisplayName()).isEqualTo("Ada");
    }

    @Test
    void anImportThatReadTheRowBeforeARenameKeepsTheRename() {
        Participant ada = service.sender(owner, "ada@acme.com", "Ada Byron", DAY1);
        em.flush();
        // Another transaction's rename: this session still holds the row without it.
        jdbc.update("UPDATE participants SET custom_name = 'Countess' WHERE id = ?", ada.getId());

        service.sender(owner, "ada@acme.com", "Ada Lovelace", DAY2);
        em.flush();
        em.refresh(ada);

        assertThat(ada.getCustomName()).isEqualTo("Countess");
        assertThat(ada.getMailName()).isEqualTo("Ada Lovelace");
    }
}

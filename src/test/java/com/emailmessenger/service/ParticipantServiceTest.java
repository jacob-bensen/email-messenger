package com.emailmessenger.service;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
import com.emailmessenger.domain.UserSettingsChangedEvent;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
@RecordApplicationEvents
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
    @Autowired ApplicationEvents events;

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
        assertThat(ada.hasMailName()).isFalse();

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
        assertThat(bob.hasMailName()).isFalse();
        assertThat(eve.getDisplayName()).isEqualTo("Eve");
    }

    @Test
    void aTypedNameIsShownAboveEveryNameFromMailUntilRemoved() {
        Participant ada = service.sender(owner, "ada@acme.com", "Ada Byron", DAY1);

        var renamed = service.rename(owner, " ADA@acme.com ", "  Mum \n (home) ");
        assertThat(renamed.outcome()).isEqualTo(ParticipantService.RenameOutcome.OK);
        assertThat(renamed.contact()).isSameAs(ada);
        assertThat(ada.getDisplayName()).isEqualTo("Mum (home)");

        service.sender(owner, "ada@acme.com", "Ada Lovelace", DAY2);
        assertThat(ada.getDisplayName()).isEqualTo("Mum (home)");
        assertThat(ada.getMailName()).isEqualTo("Ada Lovelace");

        service.rename(owner, "ada@acme.com", " ");
        assertThat(ada.isRenamed()).isFalse();
        assertThat(ada.getDisplayName()).isEqualTo("Ada Lovelace");
        assertThat(contactEvents()).isEqualTo(2);
    }

    @Test
    void renamingToTheSameNameAnnouncesNothing() {
        service.sender(owner, "ada@acme.com", "Ada", DAY1);
        service.rename(owner, "ada@acme.com", null);
        assertThat(contactEvents()).isZero();
        service.rename(owner, "ada@acme.com", "Ada");
        service.rename(owner, "ada@acme.com", "Ada");
        assertThat(contactEvents()).isEqualTo(1);
    }

    @Test
    void onlyTheOwnersOwnContactsCanBeRenamed() {
        User other = users.save(new User("names-b@example.com", "h", null));
        Participant theirs = service.sender(other, "ada@acme.com", "Ada", DAY1);
        Participant me = service.recipient(owner, "names-a@example.com", "Me");

        assertThat(service.rename(owner, "ada@acme.com", "Mum").outcome())
                .isEqualTo(ParticipantService.RenameOutcome.NOT_FOUND);
        assertThat(service.rename(owner, "names-a@example.com", "Boss").outcome())
                .isEqualTo(ParticipantService.RenameOutcome.NOT_FOUND);
        assertThat(service.rename(other, "ada@acme.com", "x".repeat(101)).outcome())
                .isEqualTo(ParticipantService.RenameOutcome.TOO_LONG);

        assertThat(theirs.getDisplayName()).isEqualTo("Ada");
        assertThat(me.getDisplayName()).isEqualTo("Me");
        assertThat(contactEvents()).isZero();
    }

    @Test
    void aRenamedNamelessContactIsStillNamedFromTheirSignatureUnderneath() {
        Participant ada = service.sender(owner, "ada@acme.com", null, DAY1);
        service.rename(owner, "ada@acme.com", "Mum");
        service.nameFromSignature(inbound(ada, SIGNED, DAY2));

        assertThat(ada.getMailName()).isEqualTo("Ada Lovelace");
        assertThat(ada.getDisplayName()).isEqualTo("Mum");
        assertThat(ada.isNamedFromSignature()).isFalse();
    }

    @Test
    void anImportHoldingAStaleContactDoesNotUndoARename() {
        Participant ada = service.sender(owner, "ada@acme.com", "Ada Byron", DAY1);
        em.flush();
        // Another transaction's rename, which this persistence context has not seen.
        em.createNativeQuery("UPDATE participants SET given_name = 'Mum' WHERE id = ?1")
                .setParameter(1, ada.getId()).executeUpdate();

        service.sender(owner, "ada@acme.com", "Ada Lovelace", DAY2);
        em.flush();
        em.clear();

        Participant stored = participants.findByOwnerAndEmail(owner, "ada@acme.com").orElseThrow();
        assertThat(stored.getDisplayName()).isEqualTo("Mum");
        assertThat(stored.getMailName()).isEqualTo("Ada Lovelace");
    }

    private long contactEvents() {
        return events.stream(UserSettingsChangedEvent.class)
                .filter(e -> e.kind() == UserSettingsChangedEvent.Kind.CONTACTS && e.userId().equals(owner.getId()))
                .count();
    }

    private Message inbound(Participant sender, String body, LocalDateTime sentAt) {
        EmailThread thread = threads.save(new EmailThread(owner, "s", null));
        return messages.save(new Message(thread, sender, "s", body, null, sentAt));
    }

    @Test
    void suggestionsMatchTheStartOfANameWordOrAddressLatestCorrespondentFirst() {
        Participant ada = service.sender(owner, "ada@mail.example", "Ada Martin", DAY1);
        Participant marcus = service.sender(owner, "marcus@acme.com", "Marcus Webb", DAY2);
        service.sender(owner, "tom@mail.example", "Tom Brandt", DAY2);
        service.sender(owner, "names-a@example.com", "Martha Owner", DAY2);
        EmailThread thread = threads.save(new EmailThread(owner, "S", "<s@x>"));
        messages.save(new Message(thread, ada, "S", "hi", null, DAY1));
        messages.save(new Message(thread, marcus, "S", "hi", null, DAY2));

        assertThat(service.suggest(owner, "ma")).containsExactly(marcus, ada);
        assertThat(service.suggest(owner, "@mail.ex")).extracting(Participant::getEmail)
                .containsExactly("ada@mail.example", "tom@mail.example");
        assertThat(service.suggest(owner, "%")).isEmpty();
    }
}

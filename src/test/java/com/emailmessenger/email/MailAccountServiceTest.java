package com.emailmessenger.email;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.MailAccount;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MailAccountRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.UserRepository;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional
@RecordApplicationEvents
class MailAccountServiceTest {

    @Autowired MailAccountService mailAccountService;
    @Autowired MailAccountRepository mailAccountRepository;
    @Autowired EmailThreadRepository threadRepository;
    @Autowired MessageRepository messageRepository;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired CredentialEncryptor encryptor;

    @Autowired ApplicationEvents events;
    @MockitoBean ImapClient imapClient;

    private User owner;

    @BeforeEach
    void setUp() {
        userService.register("mailbox-owner@example.com", "password1", "Owner");
        owner = userRepository.findByEmail("mailbox-owner@example.com").orElseThrow();
    }

    @Test
    void deleteRemovesOwnedMailbox() {
        when(imapClient.fetchRecentInbox(any(ImapCredentials.class), anyInt())).thenReturn(List.of());
        MailAccount saved = mailAccountService.connect(owner, "imap.example.com", 993, true,
                "first@example.com", "pw1");

        boolean removed = mailAccountService.delete(owner, saved.getId());

        assertThat(removed).isTrue();
        assertThat(mailAccountRepository.findById(saved.getId())).isEmpty();
        assertThat(mailAccountRepository.countByUser(owner)).isZero();
    }

    @Test
    void deletingTheDefaultSendingMailboxClearsTheDefault() {
        when(imapClient.fetchRecentInbox(any(ImapCredentials.class), anyInt())).thenReturn(List.of());
        MailAccount saved = mailAccountService.connect(owner, "imap.example.com", 993, true,
                "first@example.com", "pw1");
        mailAccountService.updateMailPreferences(owner, null, saved.getId());

        assertThat(mailAccountService.delete(owner, saved.getId())).isTrue();
        mailAccountRepository.flush();

        assertThat(userRepository.findById(owner.getId()).orElseThrow().getDefaultMailAccount()).isNull();
    }

    @Test
    void deleteForeignOrUnknownMailboxReturnsFalse() {
        assertThat(mailAccountService.delete(owner, 999_999L)).isFalse();
    }

    @Test
    void connectPersistsAccountAndImportsRecentMessages() throws Exception {
        MimeMessage m1 = plainMessage("<m1@test>", "Welcome", "alice@example.com", "First message.");
        MimeMessage m2 = plainMessage("<m2@test>", "Project kickoff", "bob@example.com", "Let's start.");
        ImapCredentials creds = ImapCredentials.password("imap.example.com", 993, true,
                "user@example.com", "app-pw");
        when(imapClient.fetchRecentInbox(eq(creds), eq(MailAccountService.INITIAL_SYNC_LIMIT)))
                .thenReturn(List.of(m1, m2));

        MailAccount saved = mailAccountService.connect(owner, "imap.example.com", 993, true,
                "user@example.com", "app-pw");

        verify(imapClient).verifyConnection(creds);
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getLastSyncedAt()).isNotNull();
        assertThat(saved.getLastSyncError()).isNull();
        assertThat(threadRepository.findByOwnerOrderByUpdatedAtDesc(owner,
                org.springframework.data.domain.PageRequest.of(0, 20)).getTotalElements()).isEqualTo(2L);
        assertThat(messageRepository.findByMessageIdHeaderAndOwner("<m1@test>", owner)).isPresent();
        assertThat(messageRepository.findByMessageIdHeaderAndOwner("<m2@test>", owner)).isPresent();
    }

    @Test
    void connectStoresEncryptedPasswordNotPlaintext() {
        when(imapClient.fetchRecentInbox(any(ImapCredentials.class), anyInt())).thenReturn(List.of());

        MailAccount saved = mailAccountService.connect(owner, "imap.example.com", 993, true,
                "user@example.com", "secret-app-password");

        assertThat(saved.getPasswordCiphertext()).isNotEqualTo("secret-app-password");
        assertThat(saved.getPasswordCiphertext()).doesNotContain("secret-app-password");
        assertThat(encryptor.decrypt(saved.getPasswordCiphertext())).isEqualTo("secret-app-password");
    }

    @Test
    void invalidCredentialsThrowAndPersistNothing() {
        doThrow(new ImapConnectionException("AUTHENTICATE failed", null))
                .when(imapClient).verifyConnection(any(ImapCredentials.class));

        ImapConnectionException ex = catchThrowableOfType(
                () -> mailAccountService.connect(owner, "imap.example.com", 993, true,
                        "user@example.com", "wrong"),
                ImapConnectionException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getMessage()).contains("AUTHENTICATE failed");
        assertThat(mailAccountRepository.findByUserOrderByCreatedAtAsc(owner)).isEmpty();
        verify(imapClient, never()).fetchRecentInbox(any(ImapCredentials.class), anyInt());
    }

    @Test
    void secondMailboxConnectsSincePaidFeaturesAreUnlocked() {
        // Mailbox caps are lifted for everyone, so a second mailbox connects fine.
        when(imapClient.fetchRecentInbox(any(ImapCredentials.class), anyInt())).thenReturn(List.of());
        mailAccountService.connect(owner, "imap.example.com", 993, true,
                "first@example.com", "pw1");
        mailAccountService.connect(owner, "imap.other.com", 993, true,
                "second@example.com", "pw2");

        assertThat(mailAccountRepository.countByUser(owner)).isEqualTo(2L);
    }

    @Test
    void fetchFailureAfterSuccessfulVerifyStillPersistsAccountWithError() {
        when(imapClient.fetchRecentInbox(any(ImapCredentials.class), anyInt()))
                .thenThrow(new ImapConnectionException("INBOX unavailable", null));

        MailAccount saved = mailAccountService.connect(owner, "imap.example.com", 993, true,
                "user@example.com", "app-pw");

        // Credentials are good; the row exists so the user can manage it.
        // Sync error is recorded so the UI can surface it on /mailboxes.
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getLastSyncedAt()).isNull();
        assertThat(saved.getLastSyncError()).isEqualTo("INBOX unavailable");
    }

    @Test
    void connectGmailOAuthPersistsXoauth2AccountWithEncryptedRefreshToken() throws Exception {
        MimeMessage m1 = plainMessage("<g1@test>", "Hi", "alice@example.com", "Hello there.");
        ImapCredentials creds = ImapCredentials.xoauth2("imap.gmail.com", 993, true,
                "mailbox-owner@example.com", "access-token-123");
        when(imapClient.fetchRecentInbox(eq(creds), eq(MailAccountService.INITIAL_SYNC_LIMIT)))
                .thenReturn(List.of(m1));

        MailAccount saved = mailAccountService.connectGmailOAuth(owner,
                "mailbox-owner@example.com", "refresh-token-xyz", "access-token-123");

        verify(imapClient).verifyConnection(creds);
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getAuthType()).isEqualTo(com.emailmessenger.domain.AuthType.XOAUTH2);
        assertThat(saved.getHost()).isEqualTo("imap.gmail.com");
        // The encrypted secret is the refresh token, not the access token.
        assertThat(encryptor.decrypt(saved.getPasswordCiphertext())).isEqualTo("refresh-token-xyz");
        assertThat(saved.getLastSyncError()).isNull();
        assertThat(messageRepository.findByMessageIdHeaderAndOwner("<g1@test>", owner)).isPresent();
    }

    @Test
    void reconnectGmailOAuthReplacesSecretAndClearsTheCircuitBreaker() {
        MailAccount account = new MailAccount(owner, "imap.gmail.com", 993, true,
                "mailbox-owner@example.com", encryptor.encrypt("dead-rt"),
                com.emailmessenger.domain.AuthType.XOAUTH2);
        account.markSyncError("Google sign-in expired; reconnect the mailbox with Google.");
        for (int i = 0; i < 5; i++) {
            account.recordPollFailure(5);
        }
        account.setNextPollAt(java.time.LocalDateTime.now().plusMinutes(10));
        account = mailAccountRepository.save(account);
        assertThat(account.isPollingSuspended()).isTrue();

        MailAccount updated = mailAccountService.reconnectGmailOAuth(
                owner, account.getId(), "fresh-rt", "fresh-at");

        verify(imapClient).verifyConnection(ImapCredentials.xoauth2(
                "imap.gmail.com", 993, true, "mailbox-owner@example.com", "fresh-at"));
        assertThat(updated.getId()).isEqualTo(account.getId());
        assertThat(encryptor.decrypt(updated.getPasswordCiphertext())).isEqualTo("fresh-rt");
        assertThat(updated.getLastSyncError()).isNull();
        assertThat(updated.getConsecutiveFailureCount()).isZero();
        assertThat(updated.isPollingSuspended()).isFalse();
        // Immediately due, so the next poll (or Sync now) runs at once.
        assertThat(updated.getNextPollAt()).isNull();
        assertThat(mailAccountRepository.countByUser(owner)).isEqualTo(1L);
        assertThat(events.stream(MailboxesChangedEvent.class)).containsExactly(new MailboxesChangedEvent(
                owner.getId(), MailboxesChangedEvent.Change.RECONNECTED, account.getId()));
    }

    @Test
    void reconnectGmailOAuthOfForeignOrUnknownMailboxThrows() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> mailAccountService.reconnectGmailOAuth(owner, 999_999L, "rt", "at"))
                .isInstanceOf(java.util.NoSuchElementException.class);
    }

    @Test
    void updateSignatureSetsStripsAndClears() {
        when(imapClient.fetchRecentInbox(any(ImapCredentials.class), anyInt())).thenReturn(List.of());
        MailAccount saved = mailAccountService.connect(owner, "imap.example.com", 993, true,
                "user@example.com", "pw");

        mailAccountService.updateSignature(owner, saved.getId(), "  Best,\nOwner  ");
        assertThat(mailAccountRepository.findById(saved.getId()).orElseThrow().getSignature())
                .isEqualTo("Best,\nOwner");

        mailAccountService.updateSignature(owner, saved.getId(), "   ");
        assertThat(mailAccountRepository.findById(saved.getId()).orElseThrow().getSignature())
                .isNull();
    }

    @Test
    void updateMailPreferencesPersistsSettingsAndMarksAccountsImmediatelyDue() {
        when(imapClient.fetchRecentInbox(any(ImapCredentials.class), anyInt())).thenReturn(List.of());
        MailAccount first = mailAccountService.connect(owner, "imap.example.com", 993, true,
                "first@example.com", "pw1");
        first.setNextPollAt(java.time.LocalDateTime.now().plusMinutes(10));
        mailAccountRepository.save(first);

        mailAccountService.updateMailPreferences(owner, 30, first.getId());

        User reloaded = userRepository.findById(owner.getId()).orElseThrow();
        assertThat(reloaded.getSyncFrequencyMinutes()).isEqualTo(30);
        assertThat(reloaded.getDefaultMailAccount().getId()).isEqualTo(first.getId());
        // The changed cadence applies now, not after the previously scheduled poll.
        assertThat(mailAccountRepository.findById(first.getId()).orElseThrow().getNextPollAt())
                .isNull();
    }

    @Test
    void updateMailPreferencesRejectsAForeignDefaultAccount() {
        userService.register("other-owner@example.com", "password1", "Other");
        User other = userRepository.findByEmail("other-owner@example.com").orElseThrow();
        when(imapClient.fetchRecentInbox(any(ImapCredentials.class), anyInt())).thenReturn(List.of());
        MailAccount foreign = mailAccountService.connect(other, "imap.example.com", 993, true,
                "foreign@example.com", "pw");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> mailAccountService.updateMailPreferences(owner, null, foreign.getId()))
                .isInstanceOf(java.util.NoSuchElementException.class);
    }

    @Test
    void updateMailPreferencesRejectsAFrequencyOutsideTheChoicesOrBelowThePlanFloor() {
        // No subscription → Free plan → 15-minute floor.
        MailSettingsException notOffered = catchThrowableOfType(MailSettingsException.class,
                () -> mailAccountService.updateMailPreferences(owner, 7, null));
        assertThat(notOffered.reason()).isEqualTo(MailSettingsException.Reason.INVALID_SYNC_FREQUENCY);

        MailSettingsException tooFast = catchThrowableOfType(MailSettingsException.class,
                () -> mailAccountService.updateMailPreferences(owner, 5, null));
        assertThat(tooFast.reason()).isEqualTo(MailSettingsException.Reason.SYNC_FREQUENCY_BELOW_PLAN);
        assertThat(tooFast.getMessage()).contains("every 15 minutes");

        assertThat(userRepository.findById(owner.getId()).orElseThrow().getSyncFrequencyMinutes()).isNull();
    }

    @Test
    void updateSignatureRejectsOverTwoThousandCharactersAndKeepsTheOld() {
        when(imapClient.fetchRecentInbox(any(ImapCredentials.class), anyInt())).thenReturn(List.of());
        MailAccount saved = mailAccountService.connect(owner, "imap.example.com", 993, true,
                "user@example.com", "pw");
        mailAccountService.updateSignature(owner, saved.getId(), "Best");

        MailSettingsException e = catchThrowableOfType(MailSettingsException.class,
                () -> mailAccountService.updateSignature(owner, saved.getId(), "x".repeat(2001)));

        assertThat(e.reason()).isEqualTo(MailSettingsException.Reason.SIGNATURE_TOO_LONG);
        assertThat(mailAccountRepository.findById(saved.getId()).orElseThrow().getSignature()).isEqualTo("Best");
        assertThat(mailAccountService.updateSignature(owner, saved.getId(), "x".repeat(2000)).getSignature())
                .hasSize(2000);
    }

    private MimeMessage plainMessage(String messageId, String subject, String from, String body)
            throws Exception {
        Session session = Session.getInstance(new Properties());
        MimeMessage msg = new MimeMessage(session);
        msg.setHeader("Message-ID", messageId);
        msg.setSubject(subject);
        msg.setFrom(new InternetAddress(from));
        msg.setRecipients(jakarta.mail.Message.RecipientType.TO,
                InternetAddress.parse("mailbox-owner@example.com"));
        msg.setText(body);
        msg.setSentDate(new Date());
        return msg;
    }

    @Test
    void everyMailboxChangeIsPublishedForTheLiveStreams() {
        when(imapClient.fetchRecentInbox(any(ImapCredentials.class), anyInt())).thenReturn(List.of());
        MailAccount saved = mailAccountService.connect(owner, "imap.example.com", 993, true,
                "first@example.com", "pw1");
        mailAccountService.updateSignature(owner, saved.getId(), "Best");
        mailAccountService.updateMailPreferences(owner, null, saved.getId());
        mailAccountService.delete(owner, saved.getId());

        assertThat(events.stream(MailboxesChangedEvent.class)).containsExactly(
                new MailboxesChangedEvent(owner.getId(), MailboxesChangedEvent.Change.CONNECTED, saved.getId()),
                new MailboxesChangedEvent(owner.getId(), MailboxesChangedEvent.Change.SIGNATURE, saved.getId()),
                new MailboxesChangedEvent(owner.getId(), MailboxesChangedEvent.Change.PREFERENCES, null),
                new MailboxesChangedEvent(owner.getId(), MailboxesChangedEvent.Change.REMOVED, saved.getId()));
    }

    @Test
    void failedConnectsAndForeignMailboxesPublishNothing() {
        doThrow(new ImapConnectionException("AUTHENTICATE failed", null))
                .when(imapClient).verifyConnection(any(ImapCredentials.class));
        catchThrowableOfType(() -> mailAccountService.connect(owner, "imap.example.com", 993, true,
                "user@example.com", "wrong"), ImapConnectionException.class);
        mailAccountService.delete(owner, 999_999L);

        assertThat(events.stream(MailboxesChangedEvent.class)).isEmpty();
    }
}

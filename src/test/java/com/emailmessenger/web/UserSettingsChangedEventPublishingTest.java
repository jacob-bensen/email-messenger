package com.emailmessenger.web;

import com.emailmessenger.auth.AccountService;
import com.emailmessenger.auth.UserService;
import com.emailmessenger.billing.BillingService;
import com.emailmessenger.billing.StripeEvent;
import com.emailmessenger.domain.MailAccount;
import com.emailmessenger.domain.Plan;
import com.emailmessenger.domain.Subscription;
import com.emailmessenger.domain.User;
import com.emailmessenger.domain.UserSettingsChangedEvent;
import com.emailmessenger.email.ImapClient;
import com.emailmessenger.email.MailAccountService;
import com.emailmessenger.email.MailSettingsException;
import com.emailmessenger.repository.SubscriptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

/**
 * docs/API.md §5.24 {@code mailboxes-changed} / {@code account-changed}: the
 * services behind both the website and the API publish when something
 * changed (fanned out by {@link ChatEventStream}), and refused changes
 * publish nothing.
 */
@SpringBootTest
@Transactional
@RecordApplicationEvents
class UserSettingsChangedEventPublishingTest {

    @Autowired ApplicationEvents events;
    @Autowired UserService userService;
    @Autowired MailAccountService mailAccounts;
    @Autowired AccountService accounts;
    @Autowired BillingService billing;
    @Autowired SubscriptionRepository subscriptions;
    @MockitoBean ImapClient imapClient;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = userService.register("ada@example.com", "correct-horse", "Ada Lovelace");
        when(imapClient.fetchRecentInbox(any(), anyInt())).thenReturn(List.of());
        events.clear();
    }

    @Test
    void everyMailboxMutationPublishesMailboxesChanged() {
        MailAccount account = mailAccounts.connect(owner, "imap.example.com", 993, true, "ada", "secret");
        assertThat(kinds()).containsExactly(UserSettingsChangedEvent.Kind.MAILBOXES);

        mailAccounts.updateSignature(owner, account.getId(), "— Ada");
        mailAccounts.updateMailPreferences(owner, null, account.getId());
        assertThat(mailAccounts.delete(owner, account.getId())).isTrue();

        assertThat(kinds()).hasSize(4).containsOnly(UserSettingsChangedEvent.Kind.MAILBOXES);
        assertThat(events.stream(UserSettingsChangedEvent.class))
                .allMatch(e -> e.userId().equals(owner.getId()));
    }

    @Test
    void refusedMailboxChangesPublishNothing() {
        assertThat(mailAccounts.delete(owner, 999_999L)).isFalse();
        assertThatThrownBy(() -> mailAccounts.updateSignature(owner, 999_999L, "x"))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> mailAccounts.updateMailPreferences(owner, 7, null))
                .isInstanceOf(MailSettingsException.class);

        assertThat(kinds()).isEmpty();
    }

    @Test
    void profileAndEmailChangesPublishAccountChanged() {
        accounts.changeDisplayName(owner, "Ada King");
        accounts.changeEmail(owner, "correct-horse", "ada@lovelace.example");

        assertThat(kinds()).containsExactly(
                UserSettingsChangedEvent.Kind.ACCOUNT, UserSettingsChangedEvent.Kind.ACCOUNT);
    }

    @Test
    void refusedAccountChangesAndPasswordChangesPublishNothing() {
        accounts.changeDisplayName(owner, "x".repeat(AccountService.MAX_DISPLAY_NAME_LENGTH + 1));
        accounts.changeEmail(owner, "wrong-password", "ada@lovelace.example");
        // A password change alters nothing a client shows (§5.4 is unchanged).
        accounts.changePassword(owner, "correct-horse", "another-horse", null);

        assertThat(kinds()).isEmpty();
    }

    @Test
    void stripeChangesToTheSubscriptionPublishAccountChanged() {
        Subscription sub = new Subscription(owner, "cus_events", "incomplete");
        sub.setPlan(Plan.PRO);
        subscriptions.save(sub);

        billing.applyStripeEvent(new StripeEvent("evt_a", "customer.subscription.updated",
                "cus_events", "sub_events", "active", null, null, null));
        billing.applyStripeEvent(new StripeEvent("evt_b", "customer.subscription.deleted",
                "cus_events", "sub_events", null, null, null, null));
        billing.applyStripeEvent(new StripeEvent("evt_c", "customer.subscription.updated",
                "cus_unknown", "sub_unknown", "active", null, null, null));

        assertThat(kinds()).containsExactly(
                UserSettingsChangedEvent.Kind.ACCOUNT, UserSettingsChangedEvent.Kind.ACCOUNT);
    }

    private List<UserSettingsChangedEvent.Kind> kinds() {
        return events.stream(UserSettingsChangedEvent.class).map(UserSettingsChangedEvent::kind).toList();
    }
}

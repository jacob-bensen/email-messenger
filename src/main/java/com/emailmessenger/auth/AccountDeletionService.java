package com.emailmessenger.auth;

import com.emailmessenger.billing.BillingException;
import com.emailmessenger.billing.StripeSubscriptionGateway;
import com.emailmessenger.domain.Subscription;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.SubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * Deletes an account and everything kept for it. Mail stays where it is at the
 * mail provider; Stripe keeps its own invoices.
 */
@Service
class AccountDeletionService {

    private static final Logger log = LoggerFactory.getLogger(AccountDeletionService.class);

    private static final int ATTEMPTS = 3;
    private static final String CANCELED = "canceled";

    private static final String MY_THREADS = "(SELECT id FROM email_threads WHERE owner_id = :id)";
    private static final String MY_MESSAGES =
            "(SELECT m.id FROM messages m JOIN email_threads t ON t.id = m.thread_id WHERE t.owner_id = :id)";
    private static final String MY_TEAMS = "(SELECT id FROM teams WHERE owner_user_id = :id)";

    /** In foreign-key order; tables not named here go with their parent row (ON DELETE CASCADE). */
    private static final List<String> DELETES = List.of(
            // Before the mail, so no sync starts on an account that is going away.
            "DELETE FROM mail_accounts WHERE user_id = :id",
            "DELETE FROM attachments WHERE message_id IN " + MY_MESSAGES,
            "DELETE FROM message_recipients WHERE message_id IN " + MY_MESSAGES,
            "UPDATE messages SET resent_message_id = NULL WHERE resent_message_id IS NOT NULL AND thread_id IN "
                    + MY_THREADS,
            "DELETE FROM messages WHERE thread_id IN " + MY_THREADS,
            "DELETE FROM email_threads WHERE owner_id = :id",
            "DELETE FROM participants WHERE owner_id = :id",
            "DELETE FROM saved_searches WHERE owner_id = :id",
            "DELETE FROM digest_email_preferences WHERE user_id = :id",
            "DELETE FROM team_invites WHERE invited_by_user_id = :id OR team_id IN " + MY_TEAMS,
            "DELETE FROM team_members WHERE user_id = :id OR team_id IN " + MY_TEAMS,
            "DELETE FROM teams WHERE owner_user_id = :id",
            "DELETE FROM plan_change_events WHERE user_id = :id",
            "DELETE FROM subscriptions WHERE user_id = :id",
            "DELETE FROM password_reset_tokens WHERE user_id = :id",
            "DELETE FROM email_verifications WHERE user_id = :id",
            "DELETE FROM auth_events WHERE user_id = :id OR email = :email",
            "DELETE FROM persistent_logins WHERE username = :email",
            "DELETE FROM users WHERE id = :id");

    enum Outcome { OK, NOT_CONFIRMED, BILLING_FAILED }

    private final PasswordEncoder passwordEncoder;
    private final SubscriptionRepository subscriptions;
    private final StripeSubscriptionGateway stripe;
    private final SignedInDeviceService devices;
    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;

    AccountDeletionService(PasswordEncoder passwordEncoder, SubscriptionRepository subscriptions,
                           StripeSubscriptionGateway stripe, SignedInDeviceService devices, JdbcClient jdbc,
                           TransactionTemplate transactions) {
        this.passwordEncoder = passwordEncoder;
        this.subscriptions = subscriptions;
        this.stripe = stripe;
        this.devices = devices;
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    /** {@code confirmation}: the password, or the account's email when it only signs in with Google. */
    Outcome delete(User user, String confirmation) {
        if (!confirmed(user, confirmation)) {
            return Outcome.NOT_CONFIRMED;
        }
        // First: an account that is gone must not go on being charged.
        if (!cancelSubscription(user)) {
            return Outcome.BILLING_FAILED;
        }
        for (int attempt = 1; ; attempt++) {
            try {
                transactions.executeWithoutResult(status -> deleteRows(user));
                log.info("Deleted account id={}", user.getId());
                return Outcome.OK;
            } catch (DataIntegrityViolationException | ConcurrencyFailureException e) {
                // A sync that was already running saved another message meanwhile.
                if (attempt == ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    private boolean confirmed(User user, String confirmation) {
        if (confirmation == null) {
            return false;
        }
        return user.isPasswordSet()
                ? passwordEncoder.matches(confirmation, user.getPasswordHash())
                : confirmation.strip().equalsIgnoreCase(user.getEmail());
    }

    private boolean cancelSubscription(User user) {
        Subscription subscription = subscriptions.findByUser(user).orElse(null);
        if (subscription == null || !StringUtils.hasText(subscription.getStripeSubscriptionId())
                || CANCELED.equals(subscription.getStatus())) {
            return true;
        }
        try {
            stripe.cancelNow(subscription.getStripeSubscriptionId());
            return true;
        } catch (BillingException e) {
            log.warn("Account id={} not deleted, its subscription could not be cancelled: {}",
                    user.getId(), e.getMessage());
            return false;
        }
    }

    private void deleteRows(User user) {
        // Closes the live streams of the user's signed-in apps too.
        devices.revokeAllExcept(user.getId(), null);
        for (String sql : DELETES) {
            JdbcClient.StatementSpec statement = jdbc.sql(sql);
            if (sql.contains(":id")) {
                statement = statement.param("id", user.getId());
            }
            if (sql.contains(":email")) {
                statement = statement.param("email", user.getEmail());
            }
            statement.update();
        }
    }
}

package com.emailmessenger.push;

import com.emailmessenger.domain.PushSubscription;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.PushSubscriptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;

/** The browsers of a user that get notifications while the site is closed. */
@Service
public class PushService {

    private static final int MAX_ENDPOINT = 1000;

    private final PushSubscriptionRepository subscriptions;
    private final PushSender sender;
    private final PushProperties properties;
    private final TransactionTemplate transactions;

    PushService(PushSubscriptionRepository subscriptions, PushSender sender, PushProperties properties,
                TransactionTemplate transactions) {
        this.subscriptions = subscriptions;
        this.sender = sender;
        this.properties = properties;
        this.transactions = transactions;
    }

    /** Idempotent. Empty when the browser's data is not usable. */
    @Transactional
    Optional<Long> subscribe(User user, String endpoint, String browserKey, String authSecret) {
        if (endpoint == null || browserKey == null || authSecret == null || endpoint.length() > MAX_ENDPOINT
                || !properties.allows(endpoint) || !WebPushCrypto.usable(browserKey, authSecret)) {
            return Optional.empty();
        }
        PushSubscription subscription = subscriptions.findByEndpoint(endpoint).orElse(null);
        if (subscription == null) {
            subscription = new PushSubscription(user, endpoint, browserKey, authSecret);
        } else {
            subscription.assign(user, browserKey, authSecret);
        }
        return Optional.of(subscriptions.save(subscription).getId());
    }

    @Transactional
    void unsubscribe(User user, String endpoint) {
        subscriptions.deleteByEndpointAndUserId(endpoint, user.getId());
    }

    @Transactional
    void unsubscribe(User user, long id) {
        subscriptions.deleteByIdAndUserId(id, user.getId());
    }

    /** After a password change: a browser signed in by somebody else must not keep showing mail. */
    @Transactional
    public void unsubscribeAll(User user) {
        subscriptions.deleteByUserId(user.getId());
    }

    boolean sendTest(User user, String endpoint) {
        PushSubscription subscription = subscriptions.findByEndpoint(endpoint)
                .filter(s -> s.getUser().getId().equals(user.getId())).orElse(null);
        return subscription != null && send(subscription, new PushNote("Notifications are on",
                "This is how new messages will show up.", "/chats", "test")) == PushSender.Outcome.SENT;
    }

    void send(long userId, List<PushNote> notes) {
        for (PushSubscription subscription : subscriptions.findByUserId(userId)) {
            for (PushNote note : notes) {
                if (send(subscription, note) != PushSender.Outcome.SENT) {
                    break;
                }
            }
        }
    }

    boolean hasSubscriptions(long userId) {
        return subscriptions.existsByUserId(userId);
    }

    private PushSender.Outcome send(PushSubscription subscription, PushNote note) {
        PushSender.Outcome outcome = sender.send(subscription.getEndpoint(), subscription.getP256dh(),
                subscription.getAuth(), note);
        if (outcome == PushSender.Outcome.GONE) {
            transactions.executeWithoutResult(status -> subscriptions.deleteGone(subscription.getId()));
        }
        return outcome;
    }
}

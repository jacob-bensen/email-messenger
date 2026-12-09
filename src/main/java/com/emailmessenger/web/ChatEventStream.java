package com.emailmessenger.web;

import com.emailmessenger.domain.DevicesChangedEvent;
import com.emailmessenger.domain.UserSettingsChangedEvent;
import com.emailmessenger.email.DeliveryFailedEvent;
import com.emailmessenger.email.NewMailEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Registry of open SSE connections (browser tabs on the chats view and API
 * clients on {@code /api/v1/events}), keyed by user id. {@link NewMailEvent}s
 * fan out here as {@code new-mail} events and {@link ConversationChangedEvent}s
 * as {@code message-sent} / {@code conversation-read},
 * {@link DeliveryFailedEvent}s as {@code message-status}, and
 * {@link UserSettingsChangedEvent}s as {@code mailboxes-changed} /
 * {@code account-changed}, and {@link DevicesChangedEvent}s as
 * {@code devices-changed}, which also closes the API streams whose token was
 * revoked ({@code docs/API.md} §5.24).
 *
 * <p>The listener runs after commit when a transaction is active (so the
 * browser's follow-up fetch sees the imported rows) and immediately otherwise
 * (the scheduler's self-invoked poll path runs without one).
 */
@Component
public class ChatEventStream {

    private static final Logger log = LoggerFactory.getLogger(ChatEventStream.class);

    /** Generous cap; the browser's EventSource reconnects transparently. */
    static final long EMITTER_TIMEOUT_MS = 30 * 60 * 1000L;

    private static final ObjectMapper JSON = new ObjectMapper();

    /** {@code tokenId} is the API token the stream was opened with; null for a website tab. */
    private record Subscriber(SseEmitter emitter, Long tokenId) {}

    private final Map<Long, List<Subscriber>> emitters = new ConcurrentHashMap<>();

    /** A website tab (session cookie): stays open until the tab or the timeout closes it. */
    public SseEmitter subscribe(Long userId) {
        return subscribe(userId, null);
    }

    /** An API client: closed early when {@code tokenId} is revoked. */
    public SseEmitter subscribe(Long userId, Long tokenId) {
        SseEmitter emitter = createEmitter();
        Subscriber subscriber = new Subscriber(emitter, tokenId);
        List<Subscriber> forUser =
                emitters.computeIfAbsent(userId, id -> new CopyOnWriteArrayList<>());
        forUser.add(subscriber);
        emitter.onCompletion(() -> remove(userId, subscriber));
        emitter.onTimeout(() -> remove(userId, subscriber));
        emitter.onError(e -> remove(userId, subscriber));
        return emitter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNewMail(NewMailEvent event) {
        broadcast(event.userId(), "new-mail", newMailData(event));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onConversationChanged(ConversationChangedEvent event) {
        broadcast(event.userId(), event.kind().eventName(), changedData(event));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onDeliveryFailed(DeliveryFailedEvent event) {
        broadcast(event.userId(), "message-status",
                json(Map.of("conversationKeys", event.conversationKeys())));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSettingsChanged(UserSettingsChangedEvent event) {
        broadcast(event.userId(), event.kind().eventName(), "{}");
    }

    /**
     * Closes the user's API streams whose token is no longer active (their
     * client's reconnect then gets 401 and signs out), and tells the rest.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onDevicesChanged(DevicesChangedEvent event) {
        List<Subscriber> forUser = emitters.get(event.userId());
        if (forUser == null) {
            return;
        }
        for (Subscriber subscriber : forUser) {
            if (subscriber.tokenId() != null && !event.activeTokenIds().contains(subscriber.tokenId())) {
                remove(event.userId(), subscriber);
                subscriber.emitter().complete();
            } else {
                send(event.userId(), subscriber, "devices-changed", "{}");
            }
        }
    }

    private void broadcast(Long userId, String eventName, String data) {
        List<Subscriber> forUser = emitters.get(userId);
        if (forUser == null) {
            return;
        }
        for (Subscriber subscriber : forUser) {
            send(userId, subscriber, eventName, data);
        }
    }

    private void send(Long userId, Subscriber subscriber, String eventName, String data) {
        try {
            subscriber.emitter().send(SseEmitter.event().name(eventName).data(data));
        } catch (Exception e) {
            // Dead connection (closed tab, dropped network) — drop it; the
            // live tab's EventSource will have reconnected on its own.
            remove(userId, subscriber);
        }
    }

    /**
     * Comment-only ping so idle connections aren't reaped by proxies, and so
     * dead emitters are discovered and dropped between mail events.
     */
    @Scheduled(fixedDelayString = "${mailbox.sse.keepalive-ms:25000}")
    void keepalive() {
        emitters.forEach((userId, forUser) -> {
            for (Subscriber subscriber : forUser) {
                try {
                    subscriber.emitter().send(SseEmitter.event().comment("ping"));
                } catch (Exception e) {
                    remove(userId, subscriber);
                }
            }
        });
    }

    static String newMailData(NewMailEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("imported", event.importedCount());
        body.put("conversationKeys", event.conversationKeys());
        return json(body);
    }

    static String changedData(ConversationChangedEvent event) {
        return json(Map.of("conversationKeys", event.conversationKeys()));
    }

    private static String json(Map<String, Object> body) {
        try {
            return JSON.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    int activeCount(Long userId) {
        List<Subscriber> forUser = emitters.get(userId);
        return forUser == null ? 0 : forUser.size();
    }

    /** Seam for tests to observe what gets sent. */
    protected SseEmitter createEmitter() {
        return new SseEmitter(EMITTER_TIMEOUT_MS);
    }

    private void remove(Long userId, Subscriber subscriber) {
        List<Subscriber> forUser = emitters.get(userId);
        if (forUser == null) {
            return;
        }
        forUser.remove(subscriber);
        if (forUser.isEmpty() && emitters.remove(userId, forUser)) {
            log.debug("Last SSE subscriber gone for user {}", userId);
        }
    }
}

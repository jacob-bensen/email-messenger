package com.emailmessenger.web;

import com.emailmessenger.domain.ContactsChangedEvent;
import com.emailmessenger.domain.DevicesChangedEvent;
import com.emailmessenger.domain.UserSettingsChangedEvent;
import com.emailmessenger.email.ConversationsRekeyedEvent;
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
 * {@link DeliveryFailedEvent}s as {@code message-status},
 * {@link ConversationsRekeyedEvent}s as {@code conversations-rekeyed},
 * {@link ContactsChangedEvent}s as {@code contacts-changed}, and
 * {@link UserSettingsChangedEvent}s as {@code mailboxes-changed} /
 * {@code account-changed} and {@link DevicesChangedEvent}s as
 * {@code devices-changed} ({@code docs/API.md} §5.24). API connections
 * remember their token, so revoking it completes them.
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

    /** {@code tokenId} is null for website (session cookie) connections. */
    private record Connection(SseEmitter emitter, Long tokenId) {}

    private final Map<Long, List<Connection>> emitters = new ConcurrentHashMap<>();

    /** A website tab (session cookie). */
    public SseEmitter subscribe(Long userId) {
        return subscribe(userId, null);
    }

    /** An API client; completed when {@code tokenId} is revoked. */
    public SseEmitter subscribe(Long userId, Long tokenId) {
        SseEmitter emitter = createEmitter();
        List<Connection> forUser =
                emitters.computeIfAbsent(userId, id -> new CopyOnWriteArrayList<>());
        forUser.add(new Connection(emitter, tokenId));
        emitter.onCompletion(() -> remove(userId, emitter));
        emitter.onTimeout(() -> remove(userId, emitter));
        emitter.onError(e -> remove(userId, emitter));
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
    public void onConversationsRekeyed(ConversationsRekeyedEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("moved", event.moved());
        body.put("conversationKeys", event.conversationKeys());
        broadcast(event.userId(), "conversations-rekeyed", json(body));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSettingsChanged(UserSettingsChangedEvent event) {
        broadcast(event.userId(), event.kind().eventName(), "{}");
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onContactsChanged(ContactsChangedEvent event) {
        broadcast(event.userId(), "contacts-changed", json(Map.of("email", event.email())));
    }

    /**
     * Completes the revoked tokens' streams first (their clients reconnect,
     * get 401 and sign out), then tells the remaining ones.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onDevicesChanged(DevicesChangedEvent event) {
        List<Connection> forUser = emitters.get(event.userId());
        if (forUser != null && !event.revokedTokenIds().isEmpty()) {
            for (Connection connection : forUser) {
                if (connection.tokenId() != null && event.revokedTokenIds().contains(connection.tokenId())) {
                    remove(event.userId(), connection.emitter());
                    connection.emitter().complete();
                }
            }
        }
        broadcast(event.userId(), "devices-changed", "{}");
    }

    private void broadcast(Long userId, String eventName, String data) {
        List<Connection> forUser = emitters.get(userId);
        if (forUser == null) {
            return;
        }
        for (Connection connection : forUser) {
            SseEmitter emitter = connection.emitter();
            try {
                emitter.send(SseEmitter.event().name(eventName).data(data));
            } catch (Exception e) {
                // Dead connection (closed tab, dropped network) — drop it; the
                // live tab's EventSource will have reconnected on its own.
                remove(userId, emitter);
            }
        }
    }

    /**
     * Comment-only ping so idle connections aren't reaped by proxies, and so
     * dead emitters are discovered and dropped between mail events.
     */
    @Scheduled(fixedDelayString = "${mailbox.sse.keepalive-ms:25000}")
    void keepalive() {
        emitters.forEach((userId, forUser) -> {
            for (Connection connection : forUser) {
                SseEmitter emitter = connection.emitter();
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (Exception e) {
                    remove(userId, emitter);
                }
            }
        });
    }

    static String newMailData(NewMailEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("imported", event.importedCount());
        body.put("conversationKeys", event.conversationKeys());
        body.put("threadIds", event.threadIds());
        return json(body);
    }

    static String changedData(ConversationChangedEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("conversationKeys", event.conversationKeys());
        body.put("threadIds", event.threadIds());
        return json(body);
    }

    private static String json(Map<String, Object> body) {
        try {
            return JSON.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    int activeCount(Long userId) {
        List<Connection> forUser = emitters.get(userId);
        return forUser == null ? 0 : forUser.size();
    }

    /** Seam for tests to observe what gets sent. */
    protected SseEmitter createEmitter() {
        return new SseEmitter(EMITTER_TIMEOUT_MS);
    }

    private void remove(Long userId, SseEmitter emitter) {
        List<Connection> forUser = emitters.get(userId);
        if (forUser == null) {
            return;
        }
        forUser.removeIf(connection -> connection.emitter() == emitter);
        if (forUser.isEmpty() && emitters.remove(userId, forUser)) {
            log.debug("Last SSE subscriber gone for user {}", userId);
        }
    }
}

package com.emailmessenger.web;

import com.emailmessenger.domain.DevicesChangedEvent;
import com.emailmessenger.domain.UserSettingsChangedEvent;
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
 * as {@code message-sent} / {@code conversation-read}, and
 * {@link UserSettingsChangedEvent}s as {@code mailboxes-changed} /
 * {@code account-changed}, and {@link DevicesChangedEvent}s as
 * {@code devices-changed} ({@code docs/API.md} §5.24). An API stream remembers
 * the token it was opened with and is closed when that token is revoked.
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

    /** {@code tokenId} is the API token behind the stream, null for a website tab. */
    private record Subscriber(SseEmitter emitter, Long tokenId) {}

    private final Map<Long, List<Subscriber>> emitters = new ConcurrentHashMap<>();

    public SseEmitter subscribe(Long userId) {
        return subscribe(userId, null);
    }

    public SseEmitter subscribe(Long userId, Long tokenId) {
        SseEmitter emitter = createEmitter();
        List<Subscriber> forUser =
                emitters.computeIfAbsent(userId, id -> new CopyOnWriteArrayList<>());
        forUser.add(new Subscriber(emitter, tokenId));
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
    public void onSettingsChanged(UserSettingsChangedEvent event) {
        broadcast(event.userId(), event.kind().eventName(), "{}");
    }

    /**
     * Every stream hears {@code devices-changed} (a revoked one too, before it
     * closes); closing a revoked token's stream makes its client reconnect and
     * get the {@code 401} at once instead of after the 30-minute rollover.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onDevicesChanged(DevicesChangedEvent event) {
        broadcast(event.userId(), "devices-changed", "{}");
        List<Subscriber> forUser = emitters.get(event.userId());
        if (forUser == null || event.revokedTokenIds().isEmpty()) {
            return;
        }
        for (Subscriber subscriber : forUser) {
            if (subscriber.tokenId() != null && event.revokedTokenIds().contains(subscriber.tokenId())) {
                remove(event.userId(), subscriber.emitter());
                subscriber.emitter().complete();
            }
        }
    }

    private void broadcast(Long userId, String eventName, String data) {
        List<Subscriber> forUser = emitters.get(userId);
        if (forUser == null) {
            return;
        }
        for (Subscriber subscriber : forUser) {
            SseEmitter emitter = subscriber.emitter();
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
            for (Subscriber subscriber : forUser) {
                try {
                    subscriber.emitter().send(SseEmitter.event().comment("ping"));
                } catch (Exception e) {
                    remove(userId, subscriber.emitter());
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

    private void remove(Long userId, SseEmitter emitter) {
        List<Subscriber> forUser = emitters.get(userId);
        if (forUser == null) {
            return;
        }
        forUser.removeIf(s -> s.emitter() == emitter);
        if (forUser.isEmpty() && emitters.remove(userId, forUser)) {
            log.debug("Last SSE subscriber gone for user {}", userId);
        }
    }
}

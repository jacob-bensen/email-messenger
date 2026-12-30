package com.emailmessenger.push;

import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.email.NewMailEvent;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.service.ConversationService;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns received mail into notifications: one per chat with its newest
 * message, or a single one when many chats got mail at once. Muted chats and
 * mail that is not new (a mailbox that was offline for days) stay silent.
 */
@Component
class NewMailPush {

    private static final int MAX_NOTES = 3;
    private static final int MAX_BODY = 160;
    private static final int MAX_TITLE = 80;
    private static final Duration RECENT = Duration.ofDays(1);

    private final PushService push;
    private final MessageRepository messages;
    private final ConversationService conversations;
    private final TransactionTemplate transactions;
    private final Clock clock;

    NewMailPush(PushService push, MessageRepository messages, ConversationService conversations,
                TransactionTemplate transactions, Clock clock) {
        this.push = push;
        this.messages = messages;
        this.conversations = conversations;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    void onNewMail(NewMailEvent event) {
        if (event.receivedMessageIds().isEmpty() || !push.hasSubscriptions(event.userId())) {
            return;
        }
        List<PushNote> notes = transactions.execute(status -> notesFor(event.receivedMessageIds()));
        push.send(event.userId(), notes);
    }

    List<PushNote> notesFor(List<Long> receivedMessageIds) {
        LocalDateTime since = LocalDateTime.now(clock).minus(RECENT);
        Map<String, Message> newestByChat = new LinkedHashMap<>();
        messages.findAllById(receivedMessageIds).stream()
                .filter(m -> m.getThread().getConversationKey() != null && !m.getThread().isMuted())
                .filter(m -> m.getSentAt() != null && m.getSentAt().isAfter(since))
                .sorted(Comparator.comparing(Message::getSentAt).reversed())
                .forEach(m -> newestByChat.putIfAbsent(m.getThread().getConversationKey(), m));
        if (newestByChat.size() > MAX_NOTES) {
            List<String> names = newestByChat.values().stream().map(NewMailPush::sender).distinct().toList();
            String body = "From " + String.join(", ", names.subList(0, Math.min(MAX_NOTES, names.size())))
                    + (names.size() > MAX_NOTES ? " and others" : "");
            return List.of(new PushNote(newestByChat.size() + " chats have new messages",
                    shorten(body, MAX_BODY), "/chats", "many"));
        }
        return newestByChat.entrySet().stream()
                .map(e -> new PushNote(shorten(sender(e.getValue()), MAX_TITLE), body(e.getValue()),
                        "/chats/" + e.getKey(), e.getKey()))
                .toList();
    }

    private String body(Message message) {
        String text = conversations.previewText(message.getBodyHtml(), message.getBodyPlain());
        return shorten(text.isEmpty() ? message.getSubject() : text, MAX_BODY);
    }

    private static String sender(Message message) {
        Participant sender = message.getSender();
        return sender.getDisplayName() == null || sender.getDisplayName().isBlank()
                ? sender.getEmail() : sender.getDisplayName().strip();
    }

    private static String shorten(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max).strip() + "…";
    }
}

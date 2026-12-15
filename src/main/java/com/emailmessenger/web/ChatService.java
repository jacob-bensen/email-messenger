package com.emailmessenger.web;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.service.ChatConversation;
import com.emailmessenger.service.ConversationService;
import com.emailmessenger.service.ConversationShared;
import com.emailmessenger.service.SignatureSnapshotService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/**
 * Loads a single conversation (all messages sharing a {@code conversationKey})
 * as a texting-style timeline. Runs in a read transaction so the lazy thread,
 * sender, recipient, and attachment associations resolve before the view model
 * is handed to the template.
 */
@Service
public class ChatService {

    private final EmailThreadRepository threads;
    private final ConversationService conversationService;
    private final OwnerAddressService ownerAddressService;
    private final SignatureSnapshotService signatureSnapshots;
    private final ApplicationEventPublisher events;

    ChatService(EmailThreadRepository threads,
                ConversationService conversationService,
                OwnerAddressService ownerAddressService,
                SignatureSnapshotService signatureSnapshots,
                ApplicationEventPublisher events) {
        this.threads = threads;
        this.conversationService = conversationService;
        this.ownerAddressService = ownerAddressService;
        this.signatureSnapshots = signatureSnapshots;
        this.events = events;
    }

    /** Timeline order for paging (docs/API.md §5.6): sent-at, missing last, then id. */
    static final Comparator<Message> TIMELINE_ORDER = Comparator
            .comparing(Message::getSentAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Message::getId);

    /**
     * One page of a conversation; {@code totalMessages} counts the whole conversation in scope
     * and {@code threads} lists all of its email threads, newest activity first.
     */
    public record ChatPage(ChatConversation conversation, int totalMessages, boolean hasMore,
                           List<ThreadSummary> threads) {}

    /** One email thread of a conversation (docs/API.md §5.6 {@code threads}). */
    public record ThreadSummary(Long id, String subject, int messageCount, LocalDateTime lastMessageAt) {}

    /** The {@code threadId} filter is not a thread of the conversation in scope. */
    public static final class UnknownThreadException extends RuntimeException {
        UnknownThreadException() {
            super("No such thread in this conversation.");
        }
    }

    /** The {@code before} cursor is not a message of the conversation in scope. */
    public static final class UnknownMessageException extends RuntimeException {
        UnknownMessageException() {
            super("No such message in this conversation.");
        }
    }

    @Transactional(readOnly = true)
    public ChatConversation buildFor(User owner, String conversationKey) {
        if (conversationKey == null || conversationKey.isBlank()) {
            return null;
        }
        List<Message> messages = threads.findMessagesByConversationKey(owner, conversationKey);
        if (messages.isEmpty()) {
            return null;
        }
        return conversationService.buildChatConversation(messages, messages,
                ownerAddressService.addressesFor(owner), signatureSnapshots.storedFor(owner.getId(), messages));
    }

    /**
     * The newest {@code limit} messages older than message {@code before} (or the
     * newest overall when {@code before} is null), scoped to {@code mailboxAddress}
     * when it is set and to the email thread {@code threadId} when that is set.
     * Members, counts and the thread list always cover the whole conversation in
     * scope. Null when there is no such conversation.
     *
     * @throws UnknownThreadException when {@code threadId} is not a thread of the conversation
     * @throws UnknownMessageException when {@code before} is not in the (thread-filtered) conversation
     */
    @Transactional(readOnly = true)
    public ChatPage page(User owner, String mailboxAddress, String conversationKey, Long threadId,
                         Long before, int limit) {
        if (conversationKey == null || conversationKey.isBlank()) {
            return null;
        }
        List<Message> loaded = mailboxAddress == null || mailboxAddress.isBlank()
                ? threads.findMessagesByConversationKey(owner, conversationKey)
                : threads.findMessagesByConversationKeyForMailbox(
                        owner, mailboxAddress.trim().toLowerCase(Locale.ROOT), conversationKey);
        if (loaded.isEmpty()) {
            return null;
        }
        List<Message> all = new ArrayList<>(loaded);
        all.sort(TIMELINE_ORDER);
        List<Message> shown = all;
        if (threadId != null) {
            shown = all.stream().filter(m -> threadId.equals(m.getThread().getId())).toList();
            if (shown.isEmpty()) {
                throw new UnknownThreadException();
            }
        }
        int end = shown.size();
        if (before != null) {
            end = indexOf(shown, before);
            if (end < 0) {
                throw new UnknownMessageException();
            }
        }
        int start = Math.max(0, end - limit);
        ChatConversation chat = conversationService.buildChatConversation(all, shown.subList(start, end),
                ownerAddressService.addressesFor(owner), signatureSnapshots.storedFor(owner.getId(), all));
        return new ChatPage(chat, all.size(), start > 0, threadSummaries(all));
    }

    /** {@code messages} in timeline order; threads ordered by their newest message, newest first. */
    static List<ThreadSummary> threadSummaries(List<Message> messages) {
        Map<Long, Integer> counts = new HashMap<>();
        Map<Long, Message> newest = new LinkedHashMap<>();
        for (int i = messages.size() - 1; i >= 0; i--) {
            Message m = messages.get(i);
            Long id = m.getThread().getId();
            counts.merge(id, 1, Integer::sum);
            newest.putIfAbsent(id, m);
        }
        List<ThreadSummary> out = new ArrayList<>(newest.size());
        newest.forEach((id, m) -> out.add(
                new ThreadSummary(id, m.getThread().getSubject(), counts.get(id), m.getSentAt())));
        return out;
    }

    private static int indexOf(List<Message> messages, long id) {
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i).getId() == id) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Same as {@link #buildFor(User, String)} but scoped to a single connected
     * account: only the conversation's threads involving {@code mailboxAddress}
     * are included, so an account's chat history stays separate from the same
     * correspondent reached through another account.
     */
    @Transactional(readOnly = true)
    public ChatConversation buildFor(User owner, String mailboxAddress, String conversationKey) {
        if (conversationKey == null || conversationKey.isBlank()) {
            return null;
        }
        String mbox = mailboxAddress == null ? "" : mailboxAddress.trim().toLowerCase(Locale.ROOT);
        List<Message> messages = threads.findMessagesByConversationKeyForMailbox(owner, mbox, conversationKey);
        if (messages.isEmpty()) {
            return null;
        }
        return conversationService.buildChatConversation(messages, messages,
                ownerAddressService.addressesFor(owner), signatureSnapshots.storedFor(owner.getId(), messages));
    }

    /**
     * The files and links shared in the whole conversation (docs/API.md §5.26),
     * scoped to {@code mailboxAddress} when it is set. Null when there is no such
     * conversation.
     */
    @Transactional(readOnly = true)
    public ConversationShared shared(User owner, String mailboxAddress, String conversationKey) {
        ChatConversation chat = mailboxAddress == null || mailboxAddress.isBlank()
                ? buildFor(owner, conversationKey)
                : buildFor(owner, mailboxAddress, conversationKey);
        return chat == null ? null : ConversationShared.of(chat);
    }

    /**
     * Marks the opened conversation's threads read. Scoped to {@code mailboxAddress}
     * when an account is selected (so the same correspondent reached via another
     * account keeps its own unread state); otherwise marks every thread of the key.
     * No-op when nothing is unread; otherwise publishes a
     * {@link ConversationChangedEvent.Kind#READ} event after commit. Returns how many threads the conversation has
     * in that scope, so 0 means there is no such conversation.
     */
    @Transactional
    public int markRead(User owner, String mailboxAddress, String conversationKey) {
        if (conversationKey == null || conversationKey.isBlank()) {
            return 0;
        }
        List<EmailThread> conversationThreads;
        if (mailboxAddress == null || mailboxAddress.isBlank()) {
            conversationThreads = threads.findThreadsByConversationKey(owner, conversationKey);
        } else {
            conversationThreads = threads.findThreadsByConversationKeyForMailbox(
                    owner, mailboxAddress.trim().toLowerCase(Locale.ROOT), conversationKey);
        }
        boolean changed = false;
        for (EmailThread thread : conversationThreads) {
            if (thread.isUnread()) {
                thread.markRead();
                changed = true;
            }
        }
        // Only a real change is published: the website's pane refresh marks
        // read again on every conversation-read event, and must not echo.
        if (changed) {
            events.publishEvent(ConversationChangedEvent.of(
                    owner.getId(), ConversationChangedEvent.Kind.READ, conversationKey));
        }
        return conversationThreads.size();
    }
}

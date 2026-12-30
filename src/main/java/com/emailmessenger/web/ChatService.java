package com.emailmessenger.web;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.service.ChatConversation;
import com.emailmessenger.service.ConversationFiling;
import com.emailmessenger.service.ConversationService;
import com.emailmessenger.service.ConversationShared;
import com.emailmessenger.service.ConversationThread;
import com.emailmessenger.service.SignatureSnapshotService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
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
    private final ConversationFiling filing;
    private final OwnerAddressService ownerAddressService;
    private final SignatureSnapshotService signatureSnapshots;
    private final ApplicationEventPublisher events;

    ChatService(EmailThreadRepository threads,
                ConversationService conversationService,
                ConversationFiling filing,
                OwnerAddressService ownerAddressService,
                SignatureSnapshotService signatureSnapshots,
                ApplicationEventPublisher events) {
        this.threads = threads;
        this.conversationService = conversationService;
        this.filing = filing;
        this.ownerAddressService = ownerAddressService;
        this.signatureSnapshots = signatureSnapshots;
        this.events = events;
    }

    /** One page of a conversation; {@code totalMessages} counts the whole conversation in scope. */
    public record ChatPage(ChatConversation conversation, int totalMessages, boolean hasMore) {}

    /** The {@code before} cursor is not a message of the conversation in scope. */
    public static final class UnknownMessageException extends RuntimeException {
        UnknownMessageException() {
            super("No such message in this conversation.");
        }
    }

    /** The {@code threadId} filter is not one of the conversation's threads in scope. */
    public static final class UnknownThreadException extends RuntimeException {
        UnknownThreadException() {
            super("No such thread in this conversation.");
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
     * when it is set and to email thread {@code threadId} when that is set
     * (docs/API.md §5.6). Members, counts and the thread list always cover the
     * whole conversation in scope. Null when there is no such conversation.
     *
     * @throws UnknownThreadException when {@code threadId} is not one of its threads
     * @throws UnknownMessageException when {@code before} is not in the (filtered) timeline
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
        all.sort(ConversationThread.TIMELINE_ORDER);
        List<Message> timeline = all;
        if (threadId != null) {
            timeline = all.stream().filter(m -> threadId.equals(m.getThread().getId())).toList();
            if (timeline.isEmpty()) {
                throw new UnknownThreadException();
            }
        }
        int end = timeline.size();
        if (before != null) {
            end = indexOf(timeline, before);
            if (end < 0) {
                throw new UnknownMessageException();
            }
        }
        int start = Math.max(0, end - limit);
        ChatConversation chat = conversationService.buildChatConversation(all, timeline.subList(start, end),
                ownerAddressService.addressesFor(owner), signatureSnapshots.storedFor(owner.getId(), all));
        return new ChatPage(chat, all.size(), start > 0);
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
     * Archives, mutes or brings back a whole conversation (docs/API.md §5.28);
     * {@code null} leaves that part as it is. False when there is no such
     * conversation.
     */
    @Transactional
    public boolean file(User owner, String conversationKey, Boolean archived, Boolean muted) {
        if (!filing.set(owner, conversationKey, archived, muted)) {
            return false;
        }
        events.publishEvent(ConversationChangedEvent.filed(owner.getId(), conversationKey));
        return true;
    }

    /**
     * Marks the opened conversation's threads read. Scoped to {@code mailboxAddress}
     * when an account is selected (so the same correspondent reached via another
     * account keeps its own unread state); otherwise marks every thread of the key.
     * With {@code threadId} only that email thread is marked (docs/API.md §5.7).
     * No-op when nothing is unread; otherwise publishes a
     * {@link ConversationChangedEvent.Kind#READ} event after commit. Returns how many threads the conversation has
     * in that scope, so 0 means there is no such conversation.
     *
     * @throws UnknownThreadException when {@code threadId} is not one of its threads
     */
    @Transactional
    public int markRead(User owner, String mailboxAddress, String conversationKey, Long threadId) {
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
        if (threadId != null && !conversationThreads.isEmpty()
                && conversationThreads.stream().noneMatch(t -> threadId.equals(t.getId()))) {
            throw new UnknownThreadException();
        }
        List<Long> turnedRead = new ArrayList<>();
        for (EmailThread thread : conversationThreads) {
            if (thread.isUnread() && (threadId == null || threadId.equals(thread.getId()))) {
                thread.markRead();
                turnedRead.add(thread.getId());
            }
        }
        // Only a real change is published: the website's pane refresh marks
        // read again on every conversation-read event, and must not echo.
        if (!turnedRead.isEmpty()) {
            events.publishEvent(ConversationChangedEvent.read(owner.getId(), conversationKey, turnedRead));
        }
        return conversationThreads.size();
    }
}

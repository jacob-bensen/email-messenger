package com.emailmessenger.web;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.MailAccount;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.MailAccountService;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.service.ChatConversation;
import com.emailmessenger.service.ChatMember;
import com.emailmessenger.service.ConversationKeyService;
import com.emailmessenger.service.OutgoingAttachment;
import com.emailmessenger.service.ReplyService;
import com.emailmessenger.service.ReplyThreading;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The send flow shared by the website's chat compose boxes and
 * {@code /api/v1} (docs/API.md §5.8–5.9): validation, recipients, sending
 * account, signature, default subject, reply-vs-new. The email is sent
 * before it is recorded, so a mail-server failure ({@code MailException})
 * leaves nothing behind. Not transactional itself: SMTP must not run inside
 * a database transaction; each record call is its own transaction.
 */
@Service
public class ChatSendService {

    public static final int MAX_BODY_LENGTH = 100_000;
    static final String DEFAULT_SUBJECT = "(no subject)";

    public enum Rejection {
        NO_RECIPIENTS("Add at least one valid recipient email address."),
        EMPTY_MESSAGE("Add a message or an attachment."),
        BODY_TOO_LONG("The message is too long."),
        NO_SUCH_CONVERSATION("No such conversation."),
        NO_SUCH_MESSAGE("That message is not in this conversation."),
        NO_SUCH_THREAD("That email thread is not in this conversation."),
        NOT_RESENDABLE("Only a message that was not delivered can be sent again, once."),
        ATTACHMENT_NOT_KEPT("A file of this message wasn't kept, so it can't be sent again."),
        NO_MEMBERS("This conversation has no one to send to.");

        private final String message;

        Rejection(String message) {
            this.message = message;
        }

        public String message() {
            return message;
        }
    }

    public static class SendRejectedException extends RuntimeException {

        private final Rejection reason;

        SendRejectedException(Rejection reason) {
            super(reason.message());
            this.reason = reason;
        }

        public Rejection reason() {
            return reason;
        }
    }

    /** {@code conversationKey} is the conversation the recorded message landed in. */
    public record SendResult(String conversationKey, Long threadId, Long messageId) {}

    private final ChatService chatService;
    private final EmailThreadRepository threads;
    private final ReplyService replyService;
    private final ReplyThreading replyThreading;
    private final OutboundMessageService outbound;
    private final MailAccountService mailAccounts;
    private final OwnerAddressService ownerAddresses;
    private final ConversationKeyService keys;
    private final ApplicationEventPublisher events;

    ChatSendService(ChatService chatService, EmailThreadRepository threads, ReplyService replyService,
                    ReplyThreading replyThreading, OutboundMessageService outbound, MailAccountService mailAccounts,
                    OwnerAddressService ownerAddresses, ConversationKeyService keys,
                    ApplicationEventPublisher events) {
        this.chatService = chatService;
        this.threads = threads;
        this.replyService = replyService;
        this.replyThreading = replyThreading;
        this.outbound = outbound;
        this.mailAccounts = mailAccounts;
        this.ownerAddresses = ownerAddresses;
        this.keys = keys;
        this.events = events;
    }

    /**
     * Sends into an existing conversation, to all its members. {@code selected}
     * (may be null) scopes the conversation and picks the sending account.
     * {@code replyToMessageId} (may be null) answers that message on its own
     * thread; else {@code threadId} (may be null) answers that thread's newest
     * message; else {@code asReply} continues the most recently active thread;
     * otherwise a new email with {@code subject} is pinned to this conversation.
     */
    public SendResult sendToConversation(User owner, MailAccount selected, String key, String body,
                                         String subject, boolean asReply, Long replyToMessageId,
                                         Long threadId, List<OutgoingAttachment> attachments) {
        List<OutgoingAttachment> files = attachments == null ? List.of() : attachments;
        String text = requireContent(body, files);
        List<MailAccount> accounts = mailAccounts.list(owner);
        ChatConversation conversation = conversationInScope(owner, selected, accounts, key);
        ReplyService.Threading threading = null;
        if (replyToMessageId != null) {
            if (!contains(conversation, replyToMessageId)) {
                throw new SendRejectedException(Rejection.NO_SUCH_MESSAGE);
            }
            threading = replyThreading.answering(replyToMessageId)
                    .orElseThrow(() -> new SendRejectedException(Rejection.NO_SUCH_MESSAGE));
        } else if (threadId != null) {
            long newest = newestInThread(conversation, threadId)
                    .orElseThrow(() -> new SendRejectedException(Rejection.NO_SUCH_THREAD));
            threading = replyThreading.answering(newest)
                    .orElseThrow(() -> new SendRejectedException(Rejection.NO_SUCH_THREAD));
        }
        List<String> recipients = conversation.members().stream().map(ChatMember::email).toList();
        if (recipients.isEmpty()) {
            throw new SendRejectedException(Rejection.NO_MEMBERS);
        }
        MailAccount sender = sendingAccount(owner, accounts, selected);
        String from = sender != null ? sender.getUsername() : owner.getEmail();
        String outgoingBody = withSignature(text, sender);
        String messageId = OutboundMessageService.newMessageId();

        if (threading == null && asReply) {
            List<EmailThread> conversationThreads = threads.findThreadsByConversationKey(owner, key);
            if (!conversationThreads.isEmpty()) {
                threading = replyThreading.latestIn(conversationThreads.get(0).getId()).orElse(null);
            }
        }
        if (threading != null) {
            replyService.sendReply(threading, outgoingBody, files, recipients, from, messageId);
            return sent(owner, outbound.recordReply(threading.threadId(), owner, outgoingBody, files,
                    messageId, threading.inReplyTo()));
        }
        String subj = subjectOrDefault(subject);
        replyService.sendNewEmail(subj, outgoingBody, files, recipients, from, messageId);
        return sent(owner, outbound.recordNewEmail(owner, key, subj, outgoingBody, recipients, files, messageId));
    }

    /**
     * "Send again" on a Not-delivered message (docs/API.md §5.8.3): its recorded
     * text and stored files go out again on its thread to the conversation's
     * current members; the copy is recorded and the original linked to it.
     */
    public SendResult resend(User owner, MailAccount selected, String key, long messageId) {
        List<MailAccount> accounts = mailAccounts.list(owner);
        ChatConversation conversation = conversationInScope(owner, selected, accounts, key);
        if (!contains(conversation, messageId)) {
            throw new SendRejectedException(Rejection.NO_SUCH_MESSAGE);
        }
        OutboundMessageService.ResendSource source = outbound.resendSource(owner, messageId)
                .orElseThrow(() -> new SendRejectedException(Rejection.NO_SUCH_MESSAGE));
        if (!source.resendable()) {
            throw new SendRejectedException(Rejection.NOT_RESENDABLE);
        }
        if (source.attachments() == null) {
            throw new SendRejectedException(Rejection.ATTACHMENT_NOT_KEPT);
        }
        List<String> recipients = conversation.members().stream().map(ChatMember::email).toList();
        if (recipients.isEmpty()) {
            throw new SendRejectedException(Rejection.NO_MEMBERS);
        }
        MailAccount sender = sendingAccount(owner, accounts, selected);
        String from = sender != null ? sender.getUsername() : owner.getEmail();
        String newMessageId = OutboundMessageService.newMessageId();
        // The recorded body already carries the signature it went out with.
        replyService.sendAgain(source.subject(), source.inReplyTo(), source.body(), source.attachments(),
                recipients, from, newMessageId);
        return sent(owner, outbound.recordResend(owner, messageId, source.body(), source.attachments(),
                newMessageId));
    }

    private ChatConversation conversationInScope(User owner, MailAccount selected, List<MailAccount> accounts,
                                                 String key) {
        String scope = ConversationListService.scopeAddress(selected, accounts);
        ChatConversation conversation = scope != null
                ? chatService.buildFor(owner, scope, key)
                : chatService.buildFor(owner, key);
        if (conversation == null) {
            throw new SendRejectedException(Rejection.NO_SUCH_CONVERSATION);
        }
        return conversation;
    }

    /** The conversation was built in scope, so this also enforces the mailbox scope. */
    private static boolean contains(ChatConversation conversation, long messageId) {
        return conversation.runs().stream()
                .flatMap(run -> run.messages().stream())
                .anyMatch(message -> message.messageId() != null && message.messageId() == messageId);
    }

    /**
     * The thread's newest message in the timeline the user sees (in scope),
     * so "reply in this thread" answers the bubble at the bottom of the filter.
     */
    private static Optional<Long> newestInThread(ChatConversation conversation, long threadId) {
        Long newest = null;
        for (var run : conversation.runs()) {
            if (run.thread() == null || run.thread().threadId() == null || run.thread().threadId() != threadId) {
                continue;
            }
            for (var message : run.messages()) {
                if (message.messageId() != null) {
                    newest = message.messageId();
                }
            }
        }
        return Optional.ofNullable(newest);
    }

    /**
     * Sends a brand-new email and files it under the recipients' conversation
     * key, which may be an existing conversation with the same people.
     */
    public SendResult startConversation(User owner, MailAccount selected, List<String> to,
                                        String subject, String body,
                                        List<OutgoingAttachment> attachments) {
        List<OutgoingAttachment> files = attachments == null ? List.of() : attachments;
        List<String> recipients = parseRecipients(to);
        if (recipients.isEmpty()) {
            throw new SendRejectedException(Rejection.NO_RECIPIENTS);
        }
        String text = requireContent(body, files);
        MailAccount sender = sendingAccount(owner, mailAccounts.list(owner), selected);
        String from = sender != null ? sender.getUsername() : owner.getEmail();
        String subj = subjectOrDefault(subject);
        String key = keys.keyFor(recipients, ownerAddresses.addressesFor(owner));
        String outgoingBody = withSignature(text, sender);

        String messageId = OutboundMessageService.newMessageId();

        replyService.sendNewEmail(subj, outgoingBody, files, recipients, from, messageId);
        return sent(owner, outbound.recordNewEmail(owner, key, subj, outgoingBody, recipients, files, messageId));
    }

    /**
     * Each entry is split on commas, semicolons and whitespace; parts without
     * an {@code @} are dropped and duplicates removed, keeping first-seen order.
     */
    static List<String> parseRecipients(List<String> entries) {
        if (entries == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String entry : entries) {
            if (entry == null || entry.isBlank()) {
                continue;
            }
            for (String part : entry.split("[,;\\s]+")) {
                String email = part.trim();
                if (!email.isEmpty() && email.contains("@") && !out.contains(email)) {
                    out.add(email);
                }
            }
        }
        return out;
    }

    private static String requireContent(String body, List<OutgoingAttachment> attachments) {
        String text = body == null ? "" : body;
        if (text.length() > MAX_BODY_LENGTH) {
            throw new SendRejectedException(Rejection.BODY_TOO_LONG);
        }
        if (text.isBlank() && attachments.isEmpty()) {
            throw new SendRejectedException(Rejection.EMPTY_MESSAGE);
        }
        return text;
    }

    private static String subjectOrDefault(String subject) {
        return subject == null || subject.isBlank() ? DEFAULT_SUBJECT : subject.trim();
    }

    /**
     * The record call has committed by now, so the event goes out at once and
     * every open stream (the sender's other devices and tabs) sees the bubble.
     */
    private SendResult sent(User owner, Message recorded) {
        EmailThread thread = recorded.getThread();
        events.publishEvent(ConversationChangedEvent.of(
                owner.getId(), ConversationChangedEvent.Kind.SENT, thread.getConversationKey()));
        return new SendResult(thread.getConversationKey(), thread.getId(), recorded.getId());
    }

    /**
     * A mailbox-scoped view wins; otherwise the user's default sending account
     * (if it still exists), then the sole connected mailbox. {@code null} means
     * the From falls back to the login email.
     */
    private static MailAccount sendingAccount(User owner, List<MailAccount> accounts, MailAccount selected) {
        if (selected != null) {
            return selected;
        }
        MailAccount preferred = owner.getDefaultMailAccount();
        if (preferred != null) {
            for (MailAccount account : accounts) {
                if (account.getId().equals(preferred.getId())) {
                    return account;
                }
            }
        }
        return accounts.size() == 1 ? accounts.get(0) : null;
    }

    /**
     * Applied before both the SMTP send and the recorded copy, so the bubble
     * matches what the recipient received.
     */
    private static String withSignature(String body, MailAccount sender) {
        if (sender == null || sender.getSignature() == null || sender.getSignature().isBlank()) {
            return body;
        }
        return body + "\n\n-- \n" + sender.getSignature().strip();
    }
}

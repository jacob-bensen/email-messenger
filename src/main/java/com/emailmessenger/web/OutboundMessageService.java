package com.emailmessenger.web;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.service.ConversationKeyService;
import com.emailmessenger.service.AttachmentContentService;
import com.emailmessenger.service.OutgoingAttachment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Records a reply the user just sent as a message in the thread, so it shows up
 * in the conversation as a "you" chat bubble, with its attachments stored so
 * the sender can download them again.
 */
@Service
class OutboundMessageService {

    private final EmailThreadRepository threadRepo;
    private final MessageRepository messageRepo;
    private final ParticipantRepository participantRepo;
    private final ConversationKeyService conversationKeyService;
    private final OwnerAddressService ownerAddressService;
    private final AttachmentContentService attachmentContents;
    private final Clock clock;

    OutboundMessageService(EmailThreadRepository threadRepo,
                           MessageRepository messageRepo,
                           ParticipantRepository participantRepo,
                           ConversationKeyService conversationKeyService,
                           OwnerAddressService ownerAddressService,
                           AttachmentContentService attachmentContents,
                           Clock clock) {
        this.threadRepo = threadRepo;
        this.messageRepo = messageRepo;
        this.participantRepo = participantRepo;
        this.conversationKeyService = conversationKeyService;
        this.ownerAddressService = ownerAddressService;
        this.attachmentContents = attachmentContents;
        this.clock = clock;
    }

    /** A fresh Message-ID for an outgoing email, sent and recorded with it. */
    static String newMessageId() {
        return "<" + UUID.randomUUID() + "@conexusmail.com>";
    }

    /**
     * Records a reply sent with {@code messageId}, answering the message whose
     * Message-ID is {@code inReplyTo} (may be null). Returns the recorded
     * message, or {@code null} when the thread is not the owner's.
     */
    @Transactional
    Message recordReply(Long threadId, User owner, String body, List<OutgoingAttachment> attachments,
                        String messageId, String inReplyTo) {
        EmailThread thread = threadRepo.findByIdAndOwner(threadId, owner).orElse(null);
        if (thread == null) {
            return null;
        }
        Participant me = resolveOwnerParticipant(owner);

        Message reply = new Message(thread, me, "Re: " + thread.getSubject(),
                body == null ? "" : body, null, LocalDateTime.now(clock));
        reply.setMessageIdHeader(messageId);
        reply.setInReplyTo(inReplyTo);
        reply.markOutbound();
        addAttachments(reply, attachments);

        Message saved = messageRepo.save(reply);
        storeContents(saved, attachments);
        thread.addMessage(saved);
        // The user just sent this from an open thread — it isn't "unread".
        thread.markRead();
        // Keep the conversation key in sync (a brand-new thread won't have one yet).
        thread.setConversationKey(
                conversationKeyService.compute(thread, ownerAddressService.addressesFor(owner)));
        threadRepo.save(thread);
        return saved;
    }

    /**
     * Records a brand-new outbound email as its own thread. The recipients are
     * added so the thread keys into the same conversation (same participant set)
     * and the message shows in that chat as a "you" bubble.
     */
    @Transactional
    Message recordNewEmail(User owner, String conversationKey, String subject, String body,
                        List<String> recipientEmails, List<OutgoingAttachment> attachments,
                        String messageId) {
        Participant me = resolveOwnerParticipant(owner);

        EmailThread thread = threadRepo.save(new EmailThread(owner, subject, messageId));
        Message message = new Message(thread, me, subject,
                body == null ? "" : body, null, LocalDateTime.now(clock));
        message.setMessageIdHeader(messageId);
        message.markOutbound();
        for (String email : recipientEmails) {
            message.addRecipient(resolveParticipant(email, null), RecipientType.TO);
        }
        addAttachments(message, attachments);

        Message saved = messageRepo.save(message);
        storeContents(saved, attachments);
        // Outbound and viewed from an open chat — not unread.
        thread.addMessage(saved, false);
        thread.markRead();
        // Pin it to the conversation the user is in, so it appears in that chat.
        thread.setConversationKey(conversationKey);
        threadRepo.save(thread);
        return saved;
    }

    /** What a failed send needs to go out again (docs/API.md §5.26). */
    record FailedSend(long messageId, long threadId, String subject, String body, String inReplyTo,
                      List<String> recipientEmails, List<OutgoingAttachment> attachments) {}

    /**
     * Snapshots one of {@code owner}'s outbound messages that a bounce marked
     * failed, with its attachment bytes. Rejects anything else.
     */
    @Transactional(readOnly = true)
    FailedSend failedSend(User owner, long messageId) {
        Message message = messageRepo.findById(messageId)
                .filter(m -> m.getThread().getOwner().getId().equals(owner.getId()))
                .orElseThrow(() -> new ChatSendService.SendRejectedException(
                        ChatSendService.Rejection.NO_SUCH_MESSAGE));
        if (!message.isOutbound() || !message.isDeliveryFailed()) {
            throw new ChatSendService.SendRejectedException(ChatSendService.Rejection.NOT_FAILED);
        }
        List<OutgoingAttachment> files = new ArrayList<>();
        for (Attachment attachment : message.getAttachments()) {
            AttachmentContentService.Download download = attachmentContents.download(owner, attachment.getId())
                    .orElseThrow(() -> new ChatSendService.SendRejectedException(
                            ChatSendService.Rejection.ATTACHMENTS_UNAVAILABLE));
            files.add(new OutgoingAttachment(download.filename(), download.mimeType(), download.content()));
        }
        List<String> recipients = message.getRecipients().stream()
                .map(r -> r.getParticipant().getEmail())
                .toList();
        return new FailedSend(message.getId(), message.getThread().getId(), message.getSubject(),
                message.getBodyPlain() == null ? "" : message.getBodyPlain(), message.getInReplyTo(),
                recipients, files);
    }

    /**
     * Records the new copy of {@code failed}, sent with {@code messageId}, in
     * the same thread and deletes the failed one, so the conversation shows the
     * message once, at the time it went out again.
     */
    @Transactional
    Message recordResend(User owner, FailedSend failed, String messageId) {
        EmailThread thread = threadRepo.findByIdAndOwner(failed.threadId(), owner).orElseThrow();
        Message copy = new Message(thread, resolveOwnerParticipant(owner), failed.subject(),
                failed.body(), null, LocalDateTime.now(clock));
        copy.setMessageIdHeader(messageId);
        copy.setInReplyTo(failed.inReplyTo());
        copy.markOutbound();
        // Keeps the participant set (and so the conversation key) of a thread
        // the failed message started.
        for (String email : failed.recipientEmails()) {
            copy.addRecipient(resolveParticipant(email, null), RecipientType.TO);
        }
        addAttachments(copy, failed.attachments());

        Message saved = messageRepo.save(copy);
        storeContents(saved, failed.attachments());
        thread.addMessage(saved, false);
        thread.markRead();
        // Absent when a concurrent resend already replaced it.
        messageRepo.findById(failed.messageId())
                .filter(m -> m.getThread().getId().equals(thread.getId()))
                .ifPresent(thread::removeMessage);
        threadRepo.save(thread);
        return saved;
    }

    private Participant resolveOwnerParticipant(User owner) {
        return resolveParticipant(owner.getEmail(), owner.getDisplayName());
    }

    private Participant resolveParticipant(String email, String displayName) {
        return participantRepo.findByEmail(email)
                .orElseGet(() -> participantRepo.save(new Participant(email, displayName)));
    }

    private void storeContents(Message saved, List<OutgoingAttachment> attachments) {
        for (int i = 0; i < attachments.size(); i++) {
            attachmentContents.store(saved.getAttachments().get(i), attachments.get(i).content());
        }
    }

    private static void addAttachments(Message message, List<OutgoingAttachment> attachments) {
        for (OutgoingAttachment att : attachments) {
            message.addAttachment(new Attachment(message, att.filename(), att.contentType(),
                    (long) att.content().length, null));
        }
    }
}

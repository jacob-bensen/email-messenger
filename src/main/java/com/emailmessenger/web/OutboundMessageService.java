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
import java.util.Optional;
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

    /**
     * What a resend of a failed message sends: the recorded subject and body
     * (signature included), the stored attachment bytes ({@code null} when a
     * file was not kept) and the threading it went out with. {@code newEmail}
     * means it started its own thread rather than answering one.
     */
    record ResendDraft(long messageId, String subject, String body, List<OutgoingAttachment> attachments,
                       boolean newEmail, String inReplyTo, LocalDateTime failedAt, String failedReason) {}

    /** The owner's own failed message {@code messageId}, or empty when it is not resendable. */
    @Transactional(readOnly = true)
    Optional<ResendDraft> resendDraft(User owner, long messageId) {
        Message message = messageRepo.findById(messageId).orElse(null);
        if (message == null || !message.isOutbound() || !message.isDeliveryFailed()
                || !message.getThread().getOwner().getId().equals(owner.getId())) {
            return Optional.empty();
        }
        List<OutgoingAttachment> files = new ArrayList<>();
        for (Attachment attachment : message.getAttachments()) {
            Optional<AttachmentContentService.Download> stored =
                    attachmentContents.download(owner, attachment.getId());
            if (stored.isEmpty()) {
                return Optional.of(draft(message, null));
            }
            AttachmentContentService.Download d = stored.get();
            files.add(new OutgoingAttachment(d.filename(), d.mimeType(), d.content()));
        }
        return Optional.of(draft(message, files));
    }

    private static ResendDraft draft(Message message, List<OutgoingAttachment> files) {
        String header = message.getMessageIdHeader();
        boolean newEmail = message.getInReplyTo() == null
                && header != null && header.equals(message.getThread().getRootMessageId());
        return new ResendDraft(message.getId(), message.getSubject(), message.getBodyPlain(), files, newEmail,
                message.getInReplyTo(), message.getDeliveryFailedAt(), message.getDeliveryError());
    }

    /** Takes the message out of "failed" so a concurrent resend cannot send it twice. */
    @Transactional
    boolean claimResend(long messageId) {
        return messageRepo.claimFailedForResend(messageId) == 1;
    }

    /** The resend was refused by the mail server: the message is failed again, as before. */
    @Transactional
    void restoreFailure(ResendDraft draft) {
        messageRepo.findById(draft.messageId())
                .ifPresent(m -> m.markDeliveryFailed(draft.failedAt(), draft.failedReason()));
    }

    @Transactional
    Message recordResend(long messageId, String newMessageId) {
        Message message = messageRepo.findById(messageId).orElseThrow();
        message.markResent(newMessageId, LocalDateTime.now(clock));
        EmailThread thread = message.getThread();
        thread.touch();
        thread.markRead();
        return message;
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

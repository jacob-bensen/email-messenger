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
import com.emailmessenger.service.ConversationFiling;
import com.emailmessenger.service.ConversationKeyService;
import com.emailmessenger.service.AttachmentContentService;
import com.emailmessenger.service.OutgoingAttachment;
import com.emailmessenger.service.ParticipantService;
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
    private final ParticipantService participants;
    private final ConversationKeyService conversationKeyService;
    private final ConversationFiling conversationFiling;
    private final OwnerAddressService ownerAddressService;
    private final AttachmentContentService attachmentContents;
    private final Clock clock;

    OutboundMessageService(EmailThreadRepository threadRepo,
                           MessageRepository messageRepo,
                           ParticipantService participants,
                           ConversationKeyService conversationKeyService,
                           ConversationFiling conversationFiling,
                           OwnerAddressService ownerAddressService,
                           AttachmentContentService attachmentContents,
                           Clock clock) {
        this.threadRepo = threadRepo;
        this.messageRepo = messageRepo;
        this.participants = participants;
        this.conversationKeyService = conversationKeyService;
        this.conversationFiling = conversationFiling;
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
        String previousKey = thread.getConversationKey();
        thread.setConversationKey(
                conversationKeyService.compute(thread, ownerAddressService.addressesFor(owner)));
        threadRepo.save(thread);
        conversationFiling.messageAdded(thread, previousKey);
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
            message.addRecipient(participants.recipient(owner, email, null), RecipientType.TO);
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
        conversationFiling.messageAdded(thread, null);
        return saved;
    }

    /**
     * What "Send again" re-sends (API.md §5.8.3): the recorded text, threading
     * and stored files of {@code owner}'s message. {@code attachments} is null
     * when a file has no stored copy.
     */
    record ResendSource(boolean resendable, long threadId, String subject, String inReplyTo,
                        String body, List<OutgoingAttachment> attachments) {}

    @Transactional(readOnly = true)
    Optional<ResendSource> resendSource(User owner, long messageId) {
        return messageRepo.findById(messageId)
                .filter(m -> m.getThread().getOwner().getId().equals(owner.getId()))
                .map(m -> new ResendSource(
                        m.isOutbound() && m.isDeliveryFailed() && m.getResentMessageId() == null,
                        m.getThread().getId(), m.getSubject(), m.getInReplyTo(),
                        m.getBodyPlain() == null ? "" : m.getBodyPlain(), storedFiles(m)));
    }

    private List<OutgoingAttachment> storedFiles(Message message) {
        List<OutgoingAttachment> files = new ArrayList<>();
        for (Attachment att : message.getAttachments()) {
            byte[] content = attachmentContents.contentOf(att).orElse(null);
            if (content == null) {
                return null;
            }
            files.add(new OutgoingAttachment(att.getFilename(), att.getMimeType(), content));
        }
        return files;
    }

    /**
     * Records the copy "Send again" sent for {@code originalId} on the
     * original's thread, with its subject and In-Reply-To, and points the
     * original at it. One transaction, so the copy never exists without the link.
     */
    @Transactional
    Message recordResend(User owner, long originalId, String body, List<OutgoingAttachment> attachments,
                         String messageId) {
        Message original = messageRepo.findById(originalId)
                .filter(m -> m.getThread().getOwner().getId().equals(owner.getId()))
                .orElseThrow(() -> new IllegalStateException("Resent message vanished: " + originalId));
        EmailThread thread = original.getThread();
        Message copy = new Message(thread, resolveOwnerParticipant(owner), original.getSubject(),
                body, null, LocalDateTime.now(clock));
        copy.setMessageIdHeader(messageId);
        copy.setInReplyTo(original.getInReplyTo());
        copy.markOutbound();
        addAttachments(copy, attachments);

        Message saved = messageRepo.save(copy);
        storeContents(saved, attachments);
        original.markResentAs(saved.getId());
        thread.addMessage(saved);
        thread.markRead();
        threadRepo.save(thread);
        conversationFiling.messageAdded(thread, thread.getConversationKey());
        return saved;
    }

    private Participant resolveOwnerParticipant(User owner) {
        return participants.recipient(owner, owner.getEmail(), owner.getDisplayName());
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

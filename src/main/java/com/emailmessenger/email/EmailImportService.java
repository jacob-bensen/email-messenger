package com.emailmessenger.email;

import com.emailmessenger.billing.PlanLimitService;
import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.service.AttachmentContentService;
import com.emailmessenger.service.ConversationFiling;
import com.emailmessenger.service.ConversationKeyService;
import com.emailmessenger.service.ParticipantService;
import com.emailmessenger.service.SignatureSnapshotService;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class EmailImportService {

    private static final Logger log = LoggerFactory.getLogger(EmailImportService.class);

    private final EmailThreadRepository threadRepo;
    private final MessageRepository messageRepo;
    private final ParticipantService participants;
    private final PlanLimitService planLimitService;
    private final ConversationKeyService conversationKeyService;
    private final ConversationFiling conversationFiling;
    private final OwnerAddressService ownerAddressService;
    private final AttachmentContentService attachmentContents;
    private final SignatureSnapshotService signatureSnapshots;
    private final MimeMessageParser parser;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    EmailImportService(EmailThreadRepository threadRepo,
                       MessageRepository messageRepo,
                       ParticipantService participants,
                       PlanLimitService planLimitService,
                       ConversationKeyService conversationKeyService,
                       ConversationFiling conversationFiling,
                       OwnerAddressService ownerAddressService,
                       AttachmentContentService attachmentContents,
                       SignatureSnapshotService signatureSnapshots,
                       ApplicationEventPublisher events,
                       Clock clock) {
        this.threadRepo = threadRepo;
        this.messageRepo = messageRepo;
        this.participants = participants;
        this.planLimitService = planLimitService;
        this.conversationKeyService = conversationKeyService;
        this.conversationFiling = conversationFiling;
        this.ownerAddressService = ownerAddressService;
        this.attachmentContents = attachmentContents;
        this.signatureSnapshots = signatureSnapshots;
        this.parser = new MimeMessageParser(attachmentContents.maxStoredBytes());
        this.events = events;
        this.clock = clock;
    }

    /**
     * Parses and persists a MimeMessage into the given owner's mailbox. Returns empty
     * if the owner has already imported this message (idempotent per-owner on Message-ID).
     * Thread assignment follows RFC 5322: References newest-first, then In-Reply-To, then
     * rootMessageId lookup — all scoped to the owner so threads never cross tenants.
     */
    @Transactional
    public Optional<Message> importMessage(MimeMessage mimeMessage, User owner) {
        return importMessage(mimeMessage, owner, false);
    }

    /**
     * As {@link #importMessage(MimeMessage, User)}, but {@code outbound=true}
     * marks the message as one the owner sent (used when importing the Sent
     * folder). Outbound messages don't flag the thread unread, and a thread
     * created solely by a sent message starts read.
     *
     * <p>A received delivery report (bounce) is never imported: it marks the
     * outbound message it names "Not delivered" instead ({@code docs/API.md}
     * §5.6 {@code delivery}) and returns empty.
     */
    @Transactional
    public Optional<Message> importMessage(MimeMessage mimeMessage, User owner, boolean outbound) {
        ParsedEmail parsed;
        try {
            if (!outbound) {
                Optional<DeliveryReportParser.DeliveryReport> report =
                        DeliveryReportParser.parse(mimeMessage);
                if (report.isPresent()) {
                    recordDeliveryReport(report.get(), owner);
                    return Optional.empty();
                }
            }
            parsed = parser.parse(mimeMessage);
        } catch (MessagingException | IOException e) {
            throw new EmailImportException("Failed to parse email message", e);
        }

        if (parsed.messageId() != null
                && messageRepo.findByMessageIdHeaderAndOwner(parsed.messageId(), owner).isPresent()) {
            return Optional.empty();
        }

        Participant sender = participants.sender(
                owner, parsed.fromEmail(), parsed.fromName(), parsed.sentAt());
        EmailThread thread = resolveThread(parsed, owner);
        boolean freshThread = thread.getMessageCount() == 0;

        Message message = new Message(thread, sender, parsed.subject(),
                parsed.bodyPlain(), parsed.bodyHtml(), parsed.sentAt());
        message.setMessageIdHeader(parsed.messageId());
        message.setInReplyTo(parsed.inReplyTo());
        if (outbound) {
            message.markOutbound();
        }

        for (ParsedEmail.AddressEntry a : parsed.toRecipients()) {
            message.addRecipient(participants.recipient(owner, a.email(), a.name()), RecipientType.TO);
        }
        for (ParsedEmail.AddressEntry a : parsed.ccRecipients()) {
            message.addRecipient(participants.recipient(owner, a.email(), a.name()), RecipientType.CC);
        }
        for (ParsedEmail.AddressEntry a : parsed.bccRecipients()) {
            message.addRecipient(participants.recipient(owner, a.email(), a.name()), RecipientType.BCC);
        }

        for (ParsedEmail.AttachmentEntry att : parsed.attachments()) {
            message.addAttachment(
                    new Attachment(message, att.filename(), att.mimeType(), att.sizeBytes(), null));
        }

        // Persist message first so cascade merge on threadRepo.save is a no-op, not a second INSERT.
        Message saved = messageRepo.save(message);
        // Attachments were added in parse order, so they line up with parsed.attachments().
        List<Attachment> savedAttachments = saved.getAttachments();
        for (int i = 0; i < savedAttachments.size(); i++) {
            attachmentContents.store(savedAttachments.get(i), parsed.attachments().get(i).content());
        }
        // Received mail flags the thread unread; the owner's own sent mail does
        // not, and a thread created solely by a sent message starts read.
        thread.addMessage(saved, !outbound);
        if (outbound && freshThread) {
            thread.markRead();
        }
        // Re-key the thread from its full participant set so a new Cc keeps the
        // conversation grouping in sync with who is actually in the thread.
        String previousKey = thread.getConversationKey();
        thread.setConversationKey(
                conversationKeyService.compute(thread, ownerAddressService.addressesFor(owner)));
        threadRepo.save(thread);
        conversationFiling.messageAdded(thread, previousKey);
        // Before the snapshot: the name tells the parser which signature line is not a title.
        participants.nameFromSignature(saved);
        signatureSnapshots.record(saved, owner.getId());
        return Optional.of(saved);
    }

    private void recordDeliveryReport(DeliveryReportParser.DeliveryReport report, User owner) {
        if (!report.failed() || report.originalMessageId() == null) {
            return;
        }
        Optional<Message> original = messageRepo
                .findByMessageIdHeaderAndOwner(report.originalMessageId(), owner)
                .filter(Message::isOutbound);
        if (original.isEmpty()) {
            log.info("Bounce for unknown message {} (user {}) dropped",
                    report.originalMessageId(), owner.getId());
            return;
        }
        Message message = original.get();
        if (message.markDeliveryFailed(LocalDateTime.now(clock), report.error())) {
            messageRepo.save(message);
            String key = message.getThread().getConversationKey();
            events.publishEvent(new DeliveryFailedEvent(owner.getId(),
                    key == null ? List.of() : List.of(key)));
        }
    }

    private EmailThread resolveThread(ParsedEmail parsed, User owner) {
        // Walk References newest-first (RFC 5322 lists oldest first, newest last)
        List<String> refs = parsed.references();
        for (int i = refs.size() - 1; i >= 0; i--) {
            Optional<Message> ref = messageRepo.findByMessageIdHeaderAndOwner(refs.get(i), owner);
            if (ref.isPresent()) return ref.get().getThread();
        }

        if (parsed.inReplyTo() != null) {
            Optional<Message> parent = messageRepo.findByMessageIdHeaderAndOwner(parsed.inReplyTo(), owner);
            if (parent.isPresent()) return parent.get().getThread();
        }

        if (parsed.messageId() != null) {
            Optional<EmailThread> existing = threadRepo.findByRootMessageIdAndOwner(parsed.messageId(), owner);
            if (existing.isPresent()) return existing.get();
        }

        // Brand-new thread — gate on the owner's plan cap before persisting.
        planLimitService.enforceCanCreateThread(owner);
        return threadRepo.save(new EmailThread(owner, parsed.subject(), parsed.messageId()));
    }
}

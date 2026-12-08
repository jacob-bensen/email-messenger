package com.emailmessenger.email;

import com.emailmessenger.billing.PlanLimitService;
import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.DeliveryStatus;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.repository.MessageRepository;
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.service.AttachmentContentService;
import com.emailmessenger.service.ConversationKeyService;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

@Service
public class EmailImportService {

    private static final Logger log = LoggerFactory.getLogger(EmailImportService.class);

    private final EmailThreadRepository threadRepo;
    private final MessageRepository messageRepo;
    private final ParticipantRepository participantRepo;
    private final PlanLimitService planLimitService;
    private final ConversationKeyService conversationKeyService;
    private final OwnerAddressService ownerAddressService;
    private final AttachmentContentService attachmentContents;
    private final MimeMessageParser parser;

    EmailImportService(EmailThreadRepository threadRepo,
                       MessageRepository messageRepo,
                       ParticipantRepository participantRepo,
                       PlanLimitService planLimitService,
                       ConversationKeyService conversationKeyService,
                       OwnerAddressService ownerAddressService,
                       AttachmentContentService attachmentContents) {
        this.threadRepo = threadRepo;
        this.messageRepo = messageRepo;
        this.participantRepo = participantRepo;
        this.planLimitService = planLimitService;
        this.conversationKeyService = conversationKeyService;
        this.ownerAddressService = ownerAddressService;
        this.attachmentContents = attachmentContents;
        this.parser = new MimeMessageParser(attachmentContents.maxStoredBytes());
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
     * <p>A bounce report for one of the owner's outbound messages is not
     * imported: it marks that message's delivery failed and returns it (so
     * callers announce its conversation), or returns empty when it changed
     * nothing (API.md §5.6 {@code delivery}).
     */
    @Transactional
    public Optional<Message> importMessage(MimeMessage mimeMessage, User owner, boolean outbound) {
        if (!outbound) {
            Optional<BounceParser.DeliveryReport> report = deliveryReport(mimeMessage);
            Optional<Message> original = report.flatMap(r ->
                    messageRepo.findByMessageIdHeaderAndOwner(r.originalMessageId(), owner)
                            .filter(Message::isOutbound));
            if (original.isPresent()) {
                return applyBounce(original.get(), report.get());
            }
        }

        ParsedEmail parsed;
        try {
            parsed = parser.parse(mimeMessage);
        } catch (MessagingException | IOException e) {
            throw new EmailImportException("Failed to parse email message", e);
        }

        if (parsed.messageId() != null
                && messageRepo.findByMessageIdHeaderAndOwner(parsed.messageId(), owner).isPresent()) {
            return Optional.empty();
        }

        Participant sender = resolveParticipant(parsed.fromEmail(), parsed.fromName());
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
            message.addRecipient(resolveParticipant(a.email(), a.name()), RecipientType.TO);
        }
        for (ParsedEmail.AddressEntry a : parsed.ccRecipients()) {
            message.addRecipient(resolveParticipant(a.email(), a.name()), RecipientType.CC);
        }
        for (ParsedEmail.AddressEntry a : parsed.bccRecipients()) {
            message.addRecipient(resolveParticipant(a.email(), a.name()), RecipientType.BCC);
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
        thread.setConversationKey(
                conversationKeyService.compute(thread, ownerAddressService.addressesFor(owner)));
        threadRepo.save(thread);
        return Optional.of(saved);
    }

    private Optional<BounceParser.DeliveryReport> deliveryReport(MimeMessage mimeMessage) {
        try {
            return BounceParser.parse(mimeMessage);
        } catch (MessagingException | IOException | RuntimeException e) {
            log.debug("Unreadable delivery report, importing it as mail: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<Message> applyBounce(Message original, BounceParser.DeliveryReport report) {
        if (!report.failed() || original.getDeliveryStatus() == DeliveryStatus.FAILED) {
            return Optional.empty();
        }
        original.markDeliveryFailed(report.error(), report.failedRecipients());
        return Optional.of(messageRepo.save(original));
    }

    private Participant resolveParticipant(String email, String displayName) {
        return participantRepo.findByEmail(email)
                .orElseGet(() -> participantRepo.save(new Participant(email, displayName)));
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

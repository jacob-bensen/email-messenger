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
import com.emailmessenger.repository.ParticipantRepository;
import com.emailmessenger.service.AttachmentContentService;
import com.emailmessenger.service.ConversationKeyService;
import com.emailmessenger.web.ConversationChangedEvent;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class EmailImportService {

    private final EmailThreadRepository threadRepo;
    private final MessageRepository messageRepo;
    private final ParticipantRepository participantRepo;
    private final PlanLimitService planLimitService;
    private final ConversationKeyService conversationKeyService;
    private final OwnerAddressService ownerAddressService;
    private final AttachmentContentService attachmentContents;
    private final MimeMessageParser parser;
    private final DeliveryReportParser reportParser = new DeliveryReportParser();
    private final ApplicationEventPublisher events;
    private final Clock clock;

    EmailImportService(EmailThreadRepository threadRepo,
                       MessageRepository messageRepo,
                       ParticipantRepository participantRepo,
                       PlanLimitService planLimitService,
                       ConversationKeyService conversationKeyService,
                       OwnerAddressService ownerAddressService,
                       AttachmentContentService attachmentContents,
                       ApplicationEventPublisher events,
                       Clock clock) {
        this.threadRepo = threadRepo;
        this.messageRepo = messageRepo;
        this.participantRepo = participantRepo;
        this.planLimitService = planLimitService;
        this.conversationKeyService = conversationKeyService;
        this.ownerAddressService = ownerAddressService;
        this.attachmentContents = attachmentContents;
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
     * <p>A received bounce report (RFC 3464) is never imported: it marks the
     * owner's outbound message it names as not delivered and returns empty
     * ({@code docs/API.md} §5.6 {@code deliveryStatus}).
     */
    @Transactional
    public Optional<Message> importMessage(MimeMessage mimeMessage, User owner, boolean outbound) {
        ParsedEmail parsed;
        try {
            if (!outbound) {
                Optional<DeliveryReport> report = reportParser.parse(mimeMessage);
                if (report.isPresent()) {
                    applyBounce(report.get(), owner);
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

    private void applyBounce(DeliveryReport report, User owner) {
        if (report.failures().isEmpty()) return;
        for (String id : report.originalMessageIds()) {
            Optional<Message> original = messageRepo.findByMessageIdHeaderAndOwner(id, owner)
                    .filter(Message::isOutbound);
            if (original.isEmpty()) continue;
            Message message = original.get();
            String before = message.getDeliveryError();
            boolean wasFailed = message.getDeliveryFailedAt() != null;
            message.markDeliveryFailed(report.reason(), LocalDateTime.now(clock));
            if (!wasFailed || !Objects.equals(before, message.getDeliveryError())) {
                messageRepo.save(message);
                events.publishEvent(ConversationChangedEvent.of(owner.getId(),
                        ConversationChangedEvent.Kind.DELIVERY_FAILED,
                        message.getThread().getConversationKey()));
            }
            return;
        }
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

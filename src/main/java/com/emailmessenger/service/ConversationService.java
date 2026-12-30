package com.emailmessenger.service;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.MessageRecipient;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.RecipientType;
import com.emailmessenger.domain.User;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ConversationService {

    private final IMTransformService imTransform;
    private final EmailBodyCleaner bodyCleaner = new EmailBodyCleaner();

    ConversationService(IMTransformService imTransform) {
        this.imTransform = imTransform;
    }

    public Conversation buildConversation(EmailThread thread) {
        List<Message> messages = thread.getMessages(); // @OrderBy sentAt ASC
        Map<String, Long> idIndex = messageIdIndex(messages);

        List<BubbleRun> runs = new ArrayList<>();
        Participant currentSender = null;
        boolean currentOutbound = false;
        List<BubbleMessage> currentBubbles = new ArrayList<>();

        for (Message msg : messages) {
            BubbleMessage bubble = toBubble(msg, idIndex, Map.of());

            Participant sender = msg.getSender();
            // New run when the sender changes OR the direction flips, so an
            // outbound reply never merges into an inbound run from the same address.
            if (currentSender == null
                    || !currentSender.getEmail().equals(sender.getEmail())
                    || currentOutbound != msg.isOutbound()) {
                if (currentSender != null) {
                    runs.add(new BubbleRun(SenderView.from(currentSender),
                            List.copyOf(currentBubbles), currentOutbound));
                }
                currentSender = sender;
                currentOutbound = msg.isOutbound();
                currentBubbles = new ArrayList<>();
            }
            currentBubbles.add(bubble);
        }

        if (currentSender != null) {
            runs.add(new BubbleRun(SenderView.from(currentSender),
                    List.copyOf(currentBubbles), currentOutbound));
        }

        return new Conversation(thread, List.copyOf(runs));
    }

    /**
     * Builds the full back-and-forth with one address as a single chronological
     * timeline: the correspondent's received messages interleaved with the
     * owner's own outbound replies. A new run starts when the thread changes or
     * the direction flips, so each run is one side of one thread and can be
     * badged with its thread and styled as received vs. "you". {@code senderEmail}
     * is the correspondent, used for the header identity.
     */
    public SenderConversation buildSenderConversation(List<Message> messages, String senderEmail) {
        BuiltRuns built = buildRuns(messages, messageIdIndex(messages), Map.of());

        // Header identity is the correspondent (the requested address), taken
        // from their first received message rather than an outbound one.
        SenderView header = null;
        for (Message msg : messages) {
            if (!msg.isOutbound() && senderEmail.equalsIgnoreCase(msg.getSender().getEmail())) {
                header = SenderView.from(msg.getSender());
                break;
            }
        }
        if (header == null && !built.runs().isEmpty()) {
            header = built.runs().get(0).sender();
        }
        return new SenderConversation(header, built.threadCount(), built.runs(),
                latestSignatureFor(messages, senderEmail));
    }

    /**
     * Builds a texting-style conversation from every message exchanged with one
     * person or group (the same participant set), already merged across threads.
     * {@code ownerAddresses} are the addresses representing "me", excluded from
     * the member list so the chat is keyed by the other people.
     */
    public ChatConversation buildChatConversation(List<Message> messages, Set<String> ownerAddresses) {
        return buildChatConversation(messages, messages, ownerAddresses, StoredSignatures.NONE);
    }

    /**
     * One page of a conversation: bubbles from {@code page}, a contiguous slice of
     * {@code all}. Members, title, thread count and reply targets come from
     * {@code all}, so they do not change from page to page. {@code stored} is
     * the owner's stored signature history of the conversation's senders
     * (every conversation); messages of {@code all} it does not cover are parsed here.
     */
    public ChatConversation buildChatConversation(List<Message> all, List<Message> page,
                                                  Set<String> ownerAddresses, StoredSignatures stored) {
        SignatureHistory.Result history = signatureHistory(all, stored);
        BuiltRuns built = buildRuns(page, messageIdIndex(all), history.changes());
        List<ChatMember> members = buildMembers(all, ownerAddresses, history, stored);
        String key = all.isEmpty() ? null : all.get(0).getThread().getConversationKey();
        String initials = members.isEmpty() ? "?" : members.get(0).initials();
        List<ConversationThread> threads = ConversationThread.of(all);
        return new ChatConversation(key, titleFor(members), initials,
                members, threads.size(), threads, built.runs(),
                all.stream().allMatch(m -> m.getThread().isArchived()),
                all.stream().anyMatch(m -> m.getThread().isMuted()));
    }

    /**
     * The non-owner participants of the conversation, each with their latest
     * signature: the newer of their latest one here and the latest stored card
     * from any of the owner's mail (docs/API.md §5.6 {@code members[].signature}).
     */
    private List<ChatMember> buildMembers(List<Message> messages, Set<String> ownerAddresses,
                                          SignatureHistory.Result history, StoredSignatures stored) {
        Set<String> owner = normalize(ownerAddresses);
        // First-seen order; upgrade to a participant carrying a display name.
        LinkedHashMap<String, Participant> byEmail = new LinkedHashMap<>();
        for (Message msg : messages) {
            consider(byEmail, msg.getSender(), owner);
            for (MessageRecipient recipient : msg.getRecipients()) {
                if (recipient.getRecipientType() != RecipientType.BCC) {
                    consider(byEmail, recipient.getParticipant(), owner);
                }
            }
        }
        Set<Long> inConversation = new HashSet<>();
        for (Message msg : messages) {
            inConversation.add(msg.getId());
        }
        List<ChatMember> members = new ArrayList<>();
        // By label, like the chats list, so a group has one title everywhere.
        List<Participant> ordered = new ArrayList<>(byEmail.values());
        ordered.sort(Comparator.comparing(ConversationService::labelFor, String.CASE_INSENSITIVE_ORDER));
        for (Participant p : ordered) {
            Signed here = latestSignedFor(messages, p.getEmail());
            Signed signed = newer(here, signedOf(stored.latestCardFrom(p.getEmail())));
            String signature = signed == null ? "" : signed.html();
            members.add(new ChatMember(p.getEmail(), p.getDisplayName(), p.isNamedFromSignature(),
                    p.isRenamed(), p.isRenamed() && p.hasMailName() ? p.getMailName() : null,
                    ConversationLabels.initials(p.getDisplayName(), p.getEmail()), labelFor(p),
                    RemotePictures.prepare(signature, p.isPicturesAllowed() || loadsPictures(messages.get(0))),
                    SignatureParser.parse(signature, p.getMailName(), p.getEmail()).orElse(null),
                    signed == null ? null : signed.message().getSentAt(),
                    signed != null && !inConversation.contains(signed.message().getId()),
                    history.pastFor(p.getEmail()), p.isPicturesAllowed()));
        }
        return members;
    }

    private record Signed(Message message, String html) {}

    private static final Comparator<Message> SIGNED_ORDER = Comparator
            .comparing(Message::getSentAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Message::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    private static Signed newer(Signed a, Signed b) {
        if (a == null || b == null) {
            return a == null ? b : a;
        }
        return SIGNED_ORDER.compare(b.message(), a.message()) > 0 ? b : a;
    }

    private Signed signedOf(Message msg) {
        if (msg == null) {
            return null;
        }
        String signature = signatureOf(msg);
        return signature.isBlank() ? null : new Signed(msg, signature);
    }

    private static void consider(Map<String, Participant> byEmail, Participant p, Set<String> owner) {
        if (p == null || p.getEmail() == null) {
            return;
        }
        String key = p.getEmail().trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty() || owner.contains(key)) {
            return;
        }
        Participant existing = byEmail.get(key);
        boolean existingUnnamed = existing == null
                || existing.getDisplayName() == null || existing.getDisplayName().isBlank();
        boolean candidateNamed = p.getDisplayName() != null && !p.getDisplayName().isBlank();
        if (existing == null || (existingUnnamed && candidateNamed)) {
            byEmail.put(key, p);
        }
    }

    private static String titleFor(List<ChatMember> members) {
        return ConversationLabels.title(members.stream().map(ChatMember::label).collect(Collectors.toList()));
    }

    private static String labelFor(Participant p) {
        return (p.getDisplayName() != null && !p.getDisplayName().isBlank())
                ? p.getDisplayName().trim() : p.getEmail();
    }

    private static Set<String> normalize(Set<String> addresses) {
        Set<String> out = new HashSet<>();
        if (addresses != null) {
            for (String a : addresses) {
                if (a != null && !a.isBlank()) {
                    out.add(a.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    /**
     * The most recent signature from {@code email}, walking newest-first so the
     * panel reflects their current sign-off. Skips outbound mail and any other
     * address. "" when none was detected.
     */
    private String latestSignatureFor(List<Message> messages, String email) {
        Signed signed = latestSignedFor(messages, email);
        return signed == null ? "" : signed.html();
    }

    private Signed latestSignedFor(List<Message> messages, String email) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            Message msg = messages.get(i);
            if (msg.isOutbound() || !email.equalsIgnoreCase(msg.getSender().getEmail())) {
                continue;
            }
            Signed signed = signedOf(msg);
            if (signed != null) {
                return signed;
            }
        }
        return null;
    }

    /** Shared bubble-run grouping: a new run per thread, sender or direction change. */
    private BuiltRuns buildRuns(List<Message> messages, Map<String, Long> idIndex,
                                Map<Long, List<SignatureChange>> signatureChanges) {
        // Identity set: EmailThread keeps default equals/hashCode, so this counts
        // distinct threads even when one recurs in non-consecutive runs.
        Set<EmailThread> distinctThreads = Collections.newSetFromMap(new IdentityHashMap<>());

        List<SenderBubbleRun> runs = new ArrayList<>();
        EmailThread currentThread = null;
        boolean currentOutbound = false;
        SenderView currentRunSender = null;
        List<BubbleMessage> currentBubbles = new ArrayList<>();

        for (Message msg : messages) {
            EmailThread thread = msg.getThread();
            distinctThreads.add(thread);
            boolean outbound = msg.isOutbound();

            if (currentThread == null || currentThread != thread || currentOutbound != outbound
                    || !sameSender(currentRunSender, msg.getSender())) {
                if (currentThread != null) {
                    runs.add(senderRun(currentRunSender, currentThread, currentBubbles, currentOutbound));
                }
                currentThread = thread;
                currentOutbound = outbound;
                currentRunSender = SenderView.from(msg.getSender());
                currentBubbles = new ArrayList<>();
            }
            currentBubbles.add(toBubble(msg, idIndex, signatureChanges));
        }
        if (currentThread != null) {
            runs.add(senderRun(currentRunSender, currentThread, currentBubbles, currentOutbound));
        }
        return new BuiltRuns(List.copyOf(runs), distinctThreads.size());
    }

    private static boolean sameSender(SenderView current, Participant next) {
        return current.email().equalsIgnoreCase(next.getEmail());
    }

    private record BuiltRuns(List<SenderBubbleRun> runs, int threadCount) {}

    private String signatureOf(Message msg) {
        if (msg.getBodyHtml() != null && !msg.getBodyHtml().isBlank()) {
            return bodyCleaner.extractSignature(msg.getBodyHtml());
        }
        String signature = imTransform.extractSignature(msg.getBodyPlain());
        return signature.isBlank() ? "" : imTransform.renderMarkdown(signature);
    }

    /** The contact card read out of an inbound message's signature, if it has one. */
    public Optional<SignatureCard> signatureCard(Message msg) {
        if (msg.isOutbound() || msg.getSender() == null) {
            return Optional.empty();
        }
        Participant sender = msg.getSender();
        // Not a name the user typed: it would not match the name line, which
        // would then read as a job title.
        return SignatureParser.parse(signatureOf(msg), sender.getMailName(), sender.getEmail());
    }

    /** The sender's name written in an inbound message's signature, if it matches their address. */
    Optional<String> signatureName(Message msg) {
        return SignatureParser.nameIn(signatureOf(msg), msg.getSender().getEmail());
    }

    /**
     * Signature history over the stored entries plus the whole conversation
     * ({@code all}), so a page's first message still compares with older pages.
     */
    private SignatureHistory.Result signatureHistory(List<Message> all, StoredSignatures stored) {
        List<SignatureHistory.Entry> entries = new ArrayList<>(stored.entries());
        for (Message msg : all) {
            if (msg.isOutbound() || msg.getSender() == null || stored.covers(msg.getId())) {
                continue;
            }
            signatureCard(msg).ifPresent(card -> entries.add(
                    new SignatureHistory.Entry(msg.getId(), msg.getSender().getEmail(), msg.getSentAt(), card)));
        }
        return SignatureHistory.of(entries);
    }

    private BubbleMessage toBubble(Message msg, Map<String, Long> idIndex,
                                   Map<Long, List<SignatureChange>> signatureChanges) {
        // List.copyOf forces the lazy attachments collection to load now, while
        // the session is open, so nothing escapes as a proxy.
        return new BubbleMessage(
            msg.getId(), buildBodyHtml(msg), msg.getSentAt(),
            List.copyOf(msg.getAttachments()), msg.isOutbound(),
            replyTargetId(msg, idIndex),
            msg.isOutbound() && msg.isDeliveryFailed(),
            msg.isOutbound() ? msg.getDeliveryError() : null,
            msg.isOutbound() ? msg.getResentMessageId() : null,
            msg.isOutbound() || msg.getId() == null
                    ? List.of() : signatureChanges.getOrDefault(msg.getId(), List.of()));
    }

    private SenderBubbleRun senderRun(SenderView sender, EmailThread thread,
                                      List<BubbleMessage> bubbles, boolean outbound) {
        return new SenderBubbleRun(
            sender, new ThreadRef(thread.getId(), thread.getSubject()),
            List.copyOf(bubbles), outbound);
    }

    /** Message-ID header → DB id, for every message in this view. */
    private Map<String, Long> messageIdIndex(List<Message> messages) {
        Map<String, Long> index = new HashMap<>();
        for (Message m : messages) {
            if (m.getMessageIdHeader() != null) {
                index.put(m.getMessageIdHeader(), m.getId());
            }
        }
        return index;
    }

    /** DB id of the in-reply-to target, if it's also present in this view. */
    private Long replyTargetId(Message msg, Map<String, Long> idIndex) {
        if (msg.getInReplyTo() == null) {
            return null;
        }
        Long target = idIndex.get(msg.getInReplyTo());
        return (target != null && !target.equals(msg.getId())) ? target : null;
    }

    /**
     * What a message adds, as plain text on one line: no quoted history, no
     * signature. Falls back to the whole body when nothing else is left.
     */
    public String previewText(String bodyHtml, String bodyPlain) {
        boolean html = bodyHtml != null && !bodyHtml.isBlank();
        String text = html
                ? Jsoup.parse(bodyCleaner.clean(bodyHtml)).text()
                : imTransform.stripQuotes(bodyPlain);
        if (text.isBlank()) {
            text = html ? Jsoup.parse(bodyHtml).text() : (bodyPlain == null ? "" : bodyPlain);
        }
        return text.replaceAll("\\s+", " ").trim();
    }

    private static boolean loadsPictures(Message msg) {
        User owner = msg.getThread().getOwner();
        return owner != null && owner.isLoadPictures();
    }

    private String buildBodyHtml(Message msg) {
        if (msg.getBodyHtml() != null && !msg.getBodyHtml().isBlank()) {
            // Strips quoted reply history + signatures + empty space, then
            // sanitizes — so the bubble shows only what this message added.
            return RemotePictures.prepare(bodyCleaner.clean(msg.getBodyHtml()),
                    loadsPictures(msg) || (!msg.isOutbound() && msg.getSender().isPicturesAllowed()));
        }
        String stripped = imTransform.stripQuotes(msg.getBodyPlain());
        return imTransform.renderMarkdown(stripped);
    }
}

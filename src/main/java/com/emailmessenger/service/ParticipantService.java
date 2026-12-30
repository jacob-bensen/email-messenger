package com.emailmessenger.service;

import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.NameSource;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
import com.emailmessenger.domain.UserSettingsChangedEvent;
import com.emailmessenger.email.OwnerAddressService;
import com.emailmessenger.repository.ParticipantRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * One owner's contacts and the rule for what each is called (docs/API.md §5.6
 * {@code members[].displayName}): the name in the newest mail they sent, else
 * one from a recipient list, else one read from their signature. A name the
 * user typed ({@link #rename}, §5.27) is shown above all of these.
 */
@Service
public class ParticipantService {

    private static final int MAX_NAME = 255;
    private static final int SIGNATURES_SEARCHED = 10;
    private static final int MAX_SUGGESTIONS = 6;

    /** Longest name a user may type for a contact (docs/API.md §5.27). */
    public static final int MAX_GIVEN_NAME = 100;

    /** {@code contact} is set only on {@link RenameOutcome#OK}. */
    public record Rename(RenameOutcome outcome, Participant contact) {}

    public enum RenameOutcome { OK, TOO_LONG, NOT_FOUND }

    private final ParticipantRepository participants;
    private final ConversationService conversationService;
    private final OwnerAddressService ownerAddresses;
    private final ApplicationEventPublisher events;

    ParticipantService(ParticipantRepository participants, ConversationService conversationService,
                       OwnerAddressService ownerAddresses, ApplicationEventPublisher events) {
        this.participants = participants;
        this.conversationService = conversationService;
        this.ownerAddresses = ownerAddresses;
        this.events = events;
    }

    /**
     * Names a contact for {@code owner} only, above every name read from mail;
     * blank goes back to that one. Shared by the website's member rail and
     * {@code PUT /api/v1/contacts/name}.
     */
    @Transactional
    public Rename rename(User owner, String email, String name) {
        String given = name == null ? "" : name.replaceAll("[\\s\\p{Cntrl}]+", " ").strip();
        if (given.length() > MAX_GIVEN_NAME) {
            return new Rename(RenameOutcome.TOO_LONG, null);
        }
        String address = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        Participant contact = ownerAddresses.addressesFor(owner).contains(address) ? null
                : participants.findByOwnerAndEmail(owner, address).orElse(null);
        if (contact == null) {
            return new Rename(RenameOutcome.NOT_FOUND, null);
        }
        String newName = given.isEmpty() ? null : given;
        if (!Objects.equals(newName, contact.isRenamed() ? contact.getDisplayName() : null)) {
            contact.rename(newName);
            events.publishEvent(UserSettingsChangedEvent.contacts(owner));
        }
        return new Rename(RenameOutcome.OK, contact);
    }

    /**
     * Whether pictures in {@code email}'s messages load without asking. False
     * when they are no contact of {@code owner}.
     */
    @Transactional
    public boolean allowPictures(User owner, String email, boolean allowed) {
        Participant contact = participants
                .findByOwnerAndEmail(owner, email == null ? "" : email.strip().toLowerCase(Locale.ROOT)).orElse(null);
        if (contact == null) {
            return false;
        }
        if (contact.isPicturesAllowed() != allowed) {
            contact.setPicturesAllowed(allowed);
            events.publishEvent(UserSettingsChangedEvent.contacts(owner));
        }
        return true;
    }

    /**
     * Up to {@link #MAX_SUGGESTIONS} people for the To field of a new message
     * whose address or name contains {@code query}, never the owner; a blank
     * query offers the latest correspondents.
     */
    @Transactional(readOnly = true)
    public List<Participant> suggest(User owner, String query) {
        String q = (query == null ? "" : query.strip().toLowerCase(Locale.ROOT)).replaceAll("[!%_]", "!$0");
        Set<String> own = ownerAddresses.addressesFor(owner);
        return participants.findSuggestions(owner, q, PageRequest.of(0, MAX_SUGGESTIONS + own.size())).stream()
                .filter(p -> !own.contains(p.getEmail().toLowerCase(Locale.ROOT)))
                .limit(MAX_SUGGESTIONS)
                .toList();
    }

    /** The sender of a message; {@code name} is its From header's, null when it has none. */
    @Transactional
    public Participant sender(User owner, String email, String name, LocalDateTime sentAt) {
        Participant p = findOrCreate(owner, email);
        String clean = cleanName(name, email);
        if (clean != null) {
            p.nameFromSender(clean, sentAt);
        }
        return p;
    }

    /** Anybody else on a message; {@code name} only fills in a missing or signature-read one. */
    @Transactional
    public Participant recipient(User owner, String email, String name) {
        Participant p = findOrCreate(owner, email);
        String clean = cleanName(name, email);
        if (clean != null && (!p.hasMailName() || p.isMailNameFromSignature())) {
            p.nameFrom(NameSource.OTHER, clean);
        }
        return p;
    }

    /** Names the sender of a received message from its signature when nothing else has. */
    @Transactional
    public void nameFromSignature(Message message) {
        Participant sender = message.getSender();
        if (message.isOutbound() || sender == null || sender.hasMailName()) {
            return;
        }
        nameFromSignatures(sender, List.of(message));
    }

    /**
     * Looks for a name in the newest signatures of up to {@code batchSize}
     * nameless participants not searched before; returns how many.
     */
    @Transactional
    public int backfillBatch(int batchSize) {
        List<Participant> pending = participants.findUnnamedUnsearched(PageRequest.of(0, batchSize));
        for (Participant p : pending) {
            nameFromSignatures(p, participants.findNewestInboundFrom(p, PageRequest.of(0, SIGNATURES_SEARCHED)));
        }
        return pending.size();
    }

    private void nameFromSignatures(Participant sender, List<Message> newestFirst) {
        Optional<String> name = newestFirst.stream()
                .map(conversationService::signatureName)
                .flatMap(Optional::stream)
                .findFirst();
        if (name.isPresent()) {
            sender.nameFrom(NameSource.SIGNATURE, name.get());
        } else {
            sender.nameFrom(NameSource.NONE, null);
        }
    }

    private Participant findOrCreate(User owner, String email) {
        return participants.findByOwnerAndEmail(owner, email)
                .orElseGet(() -> participants.save(new Participant(owner, email, null)));
    }

    /** Null for a blank name or one that only repeats the address ("'ada@acme.com'"). */
    private static String cleanName(String name, String email) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String clean = name.strip();
        if (clean.replaceAll("^['\"<]+|['\">]+$", "").strip().equalsIgnoreCase(email)) {
            return null;
        }
        return clean.length() <= MAX_NAME ? clean : clean.substring(0, MAX_NAME);
    }
}

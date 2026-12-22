package com.emailmessenger.service;

import com.emailmessenger.domain.ContactsChangedEvent;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.NameSource;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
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

/**
 * One owner's contacts and the rule for what each is called (docs/API.md §5.6
 * {@code members[].displayName}): the owner's own name for
 * them, else the name in the newest mail they sent, else
 * one from a recipient list, else one read from their signature.
 */
@Service
public class ParticipantService {

    public static final int MAX_CUSTOM_NAME = 100;
    private static final int MAX_NAME = 255;
    private static final int SIGNATURES_SEARCHED = 10;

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

    /** Nobody with that address in the owner's mail, or it is one of the owner's own. */
    public static final class UnknownContactException extends RuntimeException {
        UnknownContactException() {
            super("No such contact.");
        }
    }

    public static final class NameTooLongException extends RuntimeException {
        NameTooLongException() {
            super("Name must be " + MAX_CUSTOM_NAME + " characters or fewer.");
        }
    }

    /**
     * Gives a contact the owner's own name for them; blank (or just their
     * address) goes back to the name from mail (docs/API.md §5.27). Publishes
     * a {@link ContactsChangedEvent} when that changed anything.
     */
    @Transactional
    public Participant rename(User owner, String email, String name) {
        String address = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        List<Participant> rows = ownerAddresses.addressesFor(owner).contains(address)
                ? List.of() : participants.findContact(owner, address);
        if (rows.isEmpty()) {
            throw new UnknownContactException();
        }
        String custom = cleanName(name == null ? null : name.replaceAll("[\\s\\p{Cntrl}]+", " "), address);
        if (custom != null && custom.length() > MAX_CUSTOM_NAME) {
            throw new NameTooLongException();
        }
        boolean changed = false;
        for (Participant p : rows) {
            changed |= !Objects.equals(p.getCustomName(), custom);
            p.rename(custom);
        }
        if (changed) {
            events.publishEvent(new ContactsChangedEvent(owner.getId(), address));
        }
        return rows.getFirst();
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
        if (clean != null && (!p.isNamedByMail() || p.isNamedFromSignature())) {
            p.nameFrom(NameSource.OTHER, clean);
        }
        return p;
    }

    /** Names the sender of a received message from its signature when nothing else has. */
    @Transactional
    public void nameFromSignature(Message message) {
        Participant sender = message.getSender();
        if (message.isOutbound() || sender == null || sender.isNamedByMail()) {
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

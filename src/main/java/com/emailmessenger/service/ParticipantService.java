package com.emailmessenger.service;

import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.NameSource;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.ParticipantRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * One owner's contacts and the rule for what each is called (docs/API.md §5.6
 * {@code members[].displayName}): the name in the newest mail they sent, else
 * one from a recipient list, else one read from their signature.
 */
@Service
public class ParticipantService {

    private static final int MAX_NAME = 255;
    private static final int SIGNATURES_SEARCHED = 10;

    private final ParticipantRepository participants;
    private final ConversationService conversationService;

    ParticipantService(ParticipantRepository participants, ConversationService conversationService) {
        this.participants = participants;
        this.conversationService = conversationService;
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
        if (clean != null && (!p.isNamed() || p.isNamedFromSignature())) {
            p.nameFrom(NameSource.OTHER, clean);
        }
        return p;
    }

    /** Names the sender of a received message from its signature when nothing else has. */
    @Transactional
    public void nameFromSignature(Message message) {
        Participant sender = message.getSender();
        if (message.isOutbound() || sender == null || sender.isNamed()) {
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

package com.emailmessenger.repository;

import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ParticipantRepository extends JpaRepository<Participant, Long> {

    Optional<Participant> findByOwnerAndEmail(User owner, String email);

    /** Nameless participants whose signatures were never searched for a name. */
    @Query("""
            SELECT p FROM Participant p
            WHERE (p.mailName IS NULL OR TRIM(p.mailName) = '')
              AND p.nameSource IS NULL
            ORDER BY p.id
            """)
    List<Participant> findUnnamedUnsearched(Pageable page);

    /**
     * People with a word of their name, or their address, starting with {@code q}
     * (lowercased), latest correspondents first. A domain is matched only as
     * "@acme", or "ma" would find everybody at mail.example.
     */
    @Query("""
            SELECT p FROM Participant p
            WHERE p.owner = :owner
              AND (LOWER(p.email) LIKE CONCAT(:q, '%') ESCAPE '!'
                   OR (:q LIKE '@%' AND LOWER(p.email) LIKE CONCAT('%', :q, '%') ESCAPE '!')
                   OR CONCAT(' ', LOWER(COALESCE(p.givenName, p.mailName, ''))) LIKE CONCAT('% ', :q, '%') ESCAPE '!')
            ORDER BY (SELECT MAX(m.sentAt) FROM Message m WHERE m.sender = p) DESC NULLS LAST, p.email
            """)
    List<Participant> findSuggestions(@Param("owner") User owner, @Param("q") String q, Pageable page);

    @Query("""
            SELECT m FROM Message m
            WHERE m.sender = :sender AND m.outbound = false
            ORDER BY m.sentAt DESC, m.id DESC
            """)
    List<Message> findNewestInboundFrom(@Param("sender") Participant sender, Pageable page);
}

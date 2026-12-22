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
            WHERE (p.displayName IS NULL OR TRIM(p.displayName) = '')
              AND p.nameSource IS NULL
            ORDER BY p.id
            """)
    List<Participant> findUnnamedUnsearched(Pageable page);

    @Query("""
            SELECT m FROM Message m
            WHERE m.sender = :sender AND m.outbound = false
            ORDER BY m.sentAt DESC, m.id DESC
            """)
    List<Message> findNewestInboundFrom(@Param("sender") Participant sender, Pageable page);
}

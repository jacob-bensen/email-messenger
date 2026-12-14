package com.emailmessenger.repository;

import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.SignatureSnapshot;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface SignatureSnapshotRepository extends JpaRepository<SignatureSnapshot, Long> {

    /** Every snapshot of these senders' mail to the owner, with or without a card. */
    @Query("SELECT s FROM SignatureSnapshot s WHERE s.ownerId = :ownerId AND s.senderEmail IN :emails")
    List<SignatureSnapshot> findAllFor(@Param("ownerId") Long ownerId,
                                         @Param("emails") Collection<String> emails);

    /** Inbound messages that have no snapshot yet, oldest id first (startup backfill). */
    @Query("SELECT m FROM Message m WHERE m.outbound = false AND NOT EXISTS"
            + " (SELECT 1 FROM SignatureSnapshot s WHERE s.messageId = m.id) ORDER BY m.id")
    List<Message> findInboundWithoutSnapshot(Pageable page);
}

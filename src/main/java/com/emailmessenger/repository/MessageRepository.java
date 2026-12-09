package com.emailmessenger.repository;

import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface MessageRepository extends JpaRepository<Message, Long> {

    @Query("SELECT m FROM Message m WHERE m.messageIdHeader = :header AND m.thread.owner = :owner")
    Optional<Message> findByMessageIdHeaderAndOwner(@Param("header") String header,
                                                   @Param("owner") User owner);

    @Query("SELECT m FROM Message m WHERE m.thread.id = :threadId ORDER BY m.sentAt ASC")
    List<Message> findByThreadIdOrderBySentAtAsc(@Param("threadId") Long threadId);

    /**
     * Claims a failed outbound message for a resend by clearing its failure;
     * 0 rows means it is not failed (any more), e.g. another resend claimed it.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Message m SET m.deliveryFailedAt = NULL, m.deliveryError = NULL "
            + "WHERE m.id = :id AND m.outbound = true AND m.deliveryFailedAt IS NOT NULL")
    int claimFailedForResend(@Param("id") Long id);
}

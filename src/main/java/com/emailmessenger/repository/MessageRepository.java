package com.emailmessenger.repository;

import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MessageRepository extends JpaRepository<Message, Long> {

    @Query("SELECT m FROM Message m WHERE m.messageIdHeader = :header AND m.thread.owner = :owner")
    Optional<Message> findByMessageIdHeaderAndOwner(@Param("header") String header,
                                                   @Param("owner") User owner);

    @Query("SELECT m FROM Message m WHERE m.thread.id = :threadId ORDER BY m.sentAt ASC")
    List<Message> findByThreadIdOrderBySentAtAsc(@Param("threadId") Long threadId);

    @Query("""
            SELECT new com.emailmessenger.repository.StoredSignature(
                m.id, m.sentAt, s.email, s.displayName, m.signature)
            FROM Message m JOIN m.sender s
            WHERE m.thread.owner = :owner AND m.outbound = false
              AND LOWER(s.email) IN :emails AND m.signature IS NOT NULL AND m.signature <> ''
            ORDER BY m.sentAt ASC, m.id ASC""")
    List<StoredSignature> findStoredSignatures(@Param("owner") User owner,
                                               @Param("emails") Collection<String> emails);

    @Query("SELECT m.id FROM Message m WHERE m.outbound = false AND m.signature IS NULL ORDER BY m.id ASC")
    List<Long> findIdsWithoutSignature(Pageable page);
}

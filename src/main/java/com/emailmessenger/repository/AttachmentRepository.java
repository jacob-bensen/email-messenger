package com.emailmessenger.repository;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    List<Attachment> findByMessageId(Long messageId);

    @Query("SELECT a FROM Attachment a WHERE a.id = :id AND a.message.thread.owner = :owner")
    Optional<Attachment> findByIdAndOwner(@Param("id") Long id, @Param("owner") User owner);
}

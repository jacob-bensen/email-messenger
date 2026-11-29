package com.emailmessenger.repository;

import com.emailmessenger.domain.AttachmentContent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AttachmentContentRepository extends JpaRepository<AttachmentContent, Long> {

    @Query("""
            select c from AttachmentContent c join fetch c.attachment a
            where a.id = :attachmentId and a.message.thread.owner.id = :ownerId""")
    Optional<AttachmentContent> findOwned(@Param("attachmentId") long attachmentId, @Param("ownerId") long ownerId);
}

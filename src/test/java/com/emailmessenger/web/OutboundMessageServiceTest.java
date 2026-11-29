package com.emailmessenger.web;

import com.emailmessenger.auth.UserService;
import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.User;
import com.emailmessenger.repository.EmailThreadRepository;
import com.emailmessenger.service.AttachmentStore;
import com.emailmessenger.service.OutgoingAttachment;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class OutboundMessageServiceTest {

    @Autowired OutboundMessageService outbound;
    @Autowired AttachmentStore store;
    @Autowired UserService userService;
    @Autowired EmailThreadRepository threads;

    @Test
    void sentAttachmentsAreStoredForDownload() {
        User owner = userService.register("ada@example.com", "correct-horse", "Ada");
        EmailThread thread = threads.save(new EmailThread(owner, "Lunch", "<root@acme.com>"));
        byte[] bytes = {1, 2, 3};

        Message reply = outbound.recordReply(thread.getId(), owner, "menu attached",
                List.of(new OutgoingAttachment("menu.pdf", "application/pdf", bytes)),
                OutboundMessageService.newMessageId(), null);

        Attachment att = reply.getAttachments().get(0);
        assertThat(att.isStored()).isTrue();
        assertThat(store.load(owner, att.getId())).hasValueSatisfying(d -> {
            assertThat(d.filename()).isEqualTo("menu.pdf");
            assertThat(d.content()).containsExactly(bytes);
        });
    }
}

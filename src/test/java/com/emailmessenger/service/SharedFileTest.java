package com.emailmessenger.service;

import com.emailmessenger.domain.Attachment;
import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SharedFileTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 11, 16, 9, 30);

    @Test
    void newestMessageFirstKeepingEachMessagesFileOrder() {
        EmailThread thread = new EmailThread(new User("me@x.com", "h", "Me"), "Lunch", "<root@x>");
        Participant ada = new Participant("ada@acme.com", "Ada Lovelace");
        Message older = new Message(thread, ada, "Lunch", "menu", null, T);
        older.addAttachment(new Attachment(older, "a.pdf", "application/pdf", 10L, null));
        older.addAttachment(new Attachment(older, "b.pdf", "application/pdf", 20L, null));
        Message plain = new Message(thread, ada, "Lunch", "no files", null, T.plusMinutes(1));
        Message newer = new Message(thread, ada, "Lunch", "map", null, T.plusMinutes(2));
        newer.addAttachment(new Attachment(newer, "map.png", "image/png", null, null));

        List<SharedFile> files = SharedFile.newestFirst(List.of(older, plain, newer));

        assertThat(files).extracting(SharedFile::filename).containsExactly("map.png", "a.pdf", "b.pdf");
        assertThat(files.getFirst().sentAt()).isEqualTo(T.plusMinutes(2));
        assertThat(files.getFirst().downloadable()).isFalse();
        assertThat(files.getFirst().sender().email()).isEqualTo("ada@acme.com");
        assertThat(files.getFirst().sizeLabel()).isEmpty();
    }

    @Test
    void sizeLabelMatchesTheAppsFormat() {
        assertThat(sized(820L).sizeLabel()).isEqualTo("820 B");
        assertThat(sized(20480L).sizeLabel()).isEqualTo("20 KB");
        assertThat(sized(1_468_006L).sizeLabel()).isEqualTo("1.4 MB");
        assertThat(sized(50_000_000L).sizeLabel()).isEqualTo("48 MB");
    }

    private static SharedFile sized(Long bytes) {
        return new SharedFile(1L, "f", null, bytes, true, 1L, null, false,
                new SenderView("a@x.com", null, "A"));
    }
}

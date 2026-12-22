package com.emailmessenger.service;

import com.emailmessenger.domain.EmailThread;
import com.emailmessenger.domain.Message;
import com.emailmessenger.domain.Participant;
import com.emailmessenger.domain.User;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ConversationThreadTest {

    private final User owner = new User("me@example.com", "x", "Me");
    private final Participant bob = new Participant(null, "bob@acme.com", "Bob");

    @Test
    void listsThreadsNewestActivityFirstWithCountsAndLastSentAt() {
        EmailThread lunch = thread(1L, "Lunch");
        EmailThread invoice = thread(2L, "Invoice");
        EmailThread undated = thread(3L, null);
        List<Message> messages = List.of(
                message(10L, lunch, LocalDateTime.of(2026, 1, 1, 9, 0)),
                message(11L, invoice, LocalDateTime.of(2026, 1, 3, 9, 0)),
                message(12L, lunch, LocalDateTime.of(2026, 1, 2, 9, 0)),
                message(13L, lunch, LocalDateTime.of(2026, 1, 4, 9, 0)),
                message(14L, undated, null));

        List<ConversationThread> threads = ConversationThread.of(messages);

        // A missing sent-at sorts last in timeline order, so it is the "newest" activity.
        assertThat(threads).containsExactly(
                new ConversationThread(3L, null, 1, null, 1),
                new ConversationThread(1L, "Lunch", 3, LocalDateTime.of(2026, 1, 4, 9, 0), 3),
                new ConversationThread(2L, "Invoice", 1, LocalDateTime.of(2026, 1, 3, 9, 0), 1));
    }

    @Test
    void tiesOnSentAtAreBrokenByMessageId() {
        EmailThread a = thread(1L, "A");
        EmailThread b = thread(2L, "B");
        LocalDateTime at = LocalDateTime.of(2026, 1, 1, 9, 0);

        List<ConversationThread> threads = ConversationThread.of(List.of(message(21L, a, at), message(20L, b, at)));

        assertThat(threads).extracting(ConversationThread::id).containsExactly(1L, 2L);
    }

    @Test
    void unreadCountsReceivedMessagesAfterTheReadMarker() {
        EmailThread lunch = thread(1L, "Lunch");
        Message first = message(10L, lunch, LocalDateTime.of(2026, 1, 1, 9, 0));
        lunch.addMessage(first);
        lunch.markRead();
        Message mine = message(11L, lunch, LocalDateTime.of(2026, 1, 2, 9, 0));
        mine.markOutbound();
        lunch.addMessage(mine, false);
        Message second = message(12L, lunch, LocalDateTime.of(2026, 1, 3, 9, 0));
        lunch.addMessage(second);
        Message third = message(13L, lunch, LocalDateTime.of(2026, 1, 4, 9, 0));
        lunch.addMessage(third);

        assertThat(ConversationThread.of(List.of(first, mine, second, third)))
                .extracting(ConversationThread::unreadCount).containsExactly(2);

        lunch.markRead();

        assertThat(lunch.getReadThroughMessageId()).isEqualTo(13L);
        assertThat(ConversationThread.of(List.of(first, mine, second, third)))
                .extracting(ConversationThread::unreadCount).containsExactly(0);
    }

    @Test
    void ownMessagesDoNotCountAsUnread() {
        EmailThread thread = thread(1L, "Hi");
        Message mine = message(10L, thread, LocalDateTime.of(2026, 1, 1, 9, 0));
        mine.markOutbound();

        assertThat(ConversationThread.of(List.of(mine)))
                .extracting(ConversationThread::unreadCount).containsExactly(0);
    }

    private EmailThread thread(long id, String subject) {
        EmailThread thread = new EmailThread(owner, subject, "<" + id + "@x>");
        ReflectionTestUtils.setField(thread, "id", id);
        return thread;
    }

    private Message message(long id, EmailThread thread, LocalDateTime at) {
        Message m = new Message(thread, bob, thread.getSubject(), "body", null, at);
        ReflectionTestUtils.setField(m, "id", id);
        return m;
    }
}

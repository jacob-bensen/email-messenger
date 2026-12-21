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
import static org.assertj.core.groups.Tuple.tuple;

class ConversationThreadTest {

    private final User owner = new User("me@example.com", "x", "Me");
    private final Participant bob = new Participant("bob@acme.com", "Bob");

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
                new ConversationThread(3L, null, 1, 0, null),
                new ConversationThread(1L, "Lunch", 3, 0, LocalDateTime.of(2026, 1, 4, 9, 0)),
                new ConversationThread(2L, "Invoice", 1, 0, LocalDateTime.of(2026, 1, 3, 9, 0)));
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
    void newCountIsWhatArrivedSinceTheThreadWasLastMarkedRead() {
        EmailThread lunch = thread(1L, "Lunch");
        EmailThread invoice = thread(2L, "Invoice");
        Message m1 = message(10L, lunch, LocalDateTime.of(2026, 1, 1, 9, 0));
        Message m2 = message(11L, lunch, LocalDateTime.of(2026, 1, 2, 9, 0));
        Message m3 = message(12L, lunch, LocalDateTime.of(2026, 1, 3, 9, 0));
        Message m4 = message(13L, invoice, LocalDateTime.of(2026, 1, 4, 9, 0));
        lunch.addMessage(m1);
        lunch.markRead();
        lunch.addMessage(m2);
        lunch.addMessage(m3, false);
        invoice.addMessage(m4);

        List<ConversationThread> threads = ConversationThread.of(List.of(m1, m2, m3, m4));

        assertThat(threads).extracting(ConversationThread::id, ConversationThread::newCount)
                .containsExactly(tuple(2L, 1),
                        tuple(1L, 2));

        lunch.markRead();
        assertThat(ConversationThread.of(List.of(m1, m2, m3, m4)))
                .extracting(ConversationThread::newCount).containsExactly(1, 0);
    }

    @Test
    void newCountNeverExceedsTheMessagesInScope() {
        EmailThread lunch = thread(1L, "Lunch");
        Message m1 = message(10L, lunch, LocalDateTime.of(2026, 1, 1, 9, 0));
        Message m2 = message(11L, lunch, LocalDateTime.of(2026, 1, 2, 9, 0));
        lunch.addMessage(m1);
        lunch.addMessage(m2);

        assertThat(ConversationThread.of(List.of(m2)))
                .extracting(ConversationThread::newCount).containsExactly(1);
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

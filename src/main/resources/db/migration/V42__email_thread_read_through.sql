-- Per-thread read marker for docs/API.md §5.6 threads[].unreadCount: the
-- newest message id a thread held when it was last marked read. Unread
-- threads count their received messages after it (all of them when NULL).
ALTER TABLE email_threads
    ADD COLUMN read_through_message_id BIGINT;

-- Threads already read are read through their newest message, so their next
-- mail counts from there rather than from the start of the thread.
UPDATE email_threads t
   SET read_through_message_id = (SELECT MAX(m.id) FROM messages m WHERE m.thread_id = t.id)
 WHERE t.unread = FALSE;

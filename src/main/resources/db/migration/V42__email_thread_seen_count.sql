-- How many of a thread's messages the owner has seen: set to message_count
-- whenever the conversation is marked read, so message_count - seen is the
-- "N new in # subject" count of docs/API.md §5.6 threads[].newCount for mail
-- that arrived while the conversation was closed. Existing threads start
-- fully seen: there is no record of what was viewed before this column.
ALTER TABLE email_threads
    ADD COLUMN seen_message_count INT NOT NULL DEFAULT 0;

UPDATE email_threads SET seen_message_count = message_count;

-- "Send again" on a Not-delivered message records a new copy; the original
-- points at it (API.md §5.6 `resentAsId`, §5.8.3).
ALTER TABLE messages ADD COLUMN resent_message_id BIGINT;
ALTER TABLE messages ADD CONSTRAINT fk_messages_resent_message
    FOREIGN KEY (resent_message_id) REFERENCES messages (id);

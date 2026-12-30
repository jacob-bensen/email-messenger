-- Deleting an account checks this foreign key once per deleted message, which
-- without an index reads the whole table each time.
CREATE INDEX idx_messages_resent_message ON messages (resent_message_id);

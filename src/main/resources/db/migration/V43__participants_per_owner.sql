-- Contacts belong to one user (API.md §5.6 `members[].displayName`): with one
-- global row per address, the first user to receive a name for it set that
-- name for everybody. Every owner gets their own copy of the participants
-- their mail refers to, and their messages point at it.
ALTER TABLE participants ADD COLUMN owner_id BIGINT;
-- SENDER / OTHER / SIGNATURE / NONE (domain.NameSource); NULL = from before V43.
ALTER TABLE participants ADD COLUMN name_source VARCHAR(16);
-- When the mail whose From header gave the name was sent (SENDER only).
ALTER TABLE participants ADD COLUMN name_sent_at TIMESTAMP;

ALTER TABLE participants DROP CONSTRAINT uq_participants_email;

INSERT INTO participants (owner_id, email, display_name, created_at)
SELECT used.owner_id, p.email, p.display_name, p.created_at
  FROM participants p
  JOIN (SELECT t.owner_id AS owner_id, m.sender_id AS participant_id
          FROM messages m JOIN email_threads t ON t.id = m.thread_id
        UNION
        SELECT t.owner_id, r.participant_id
          FROM message_recipients r
          JOIN messages m ON m.id = r.message_id
          JOIN email_threads t ON t.id = m.thread_id) used
    ON used.participant_id = p.id;

ALTER TABLE participants ADD CONSTRAINT uq_participants_owner_email UNIQUE (owner_id, email);

UPDATE messages
   SET sender_id = (SELECT mine.id
                      FROM participants shared
                      JOIN participants mine ON mine.email = shared.email
                      JOIN email_threads t ON t.owner_id = mine.owner_id
                     WHERE shared.id = messages.sender_id
                       AND t.id = messages.thread_id);

UPDATE message_recipients
   SET participant_id = (SELECT mine.id
                           FROM participants shared
                           JOIN participants mine ON mine.email = shared.email
                           JOIN email_threads t ON t.owner_id = mine.owner_id
                           JOIN messages m ON m.thread_id = t.id
                          WHERE shared.id = message_recipients.participant_id
                            AND m.id = message_recipients.message_id);

DELETE FROM participants WHERE owner_id IS NULL;

ALTER TABLE participants ALTER COLUMN owner_id SET NOT NULL;
ALTER TABLE participants ADD CONSTRAINT fk_participants_owner
    FOREIGN KEY (owner_id) REFERENCES users (id);

-- The delete and the new lookups go through these foreign keys.
CREATE INDEX idx_messages_sender_id ON messages (sender_id);

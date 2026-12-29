-- Each inbound message's signature read into contact fields at import, so
-- signature changes and past contact details span every conversation with
-- that sender (API.md §5.6 `signatureChanges`, `members[].pastDetails`).
-- One row per parsed message; has_card is false when no signature (or no
-- contact field) was found, so the startup backfill never re-parses it.
-- phones: one "label<TAB>number<TAB>tel" line each; sites: one URL per line.
CREATE TABLE signature_snapshots (
    message_id   BIGINT       PRIMARY KEY,
    owner_id     BIGINT       NOT NULL,
    sender_email VARCHAR(320) NOT NULL,
    sent_at      TIMESTAMP    NOT NULL,
    has_card     BOOLEAN      NOT NULL,
    title        VARCHAR(255),
    company      VARCHAR(255),
    phones       TEXT,
    sites        TEXT,
    CONSTRAINT fk_signature_snapshots_message
        FOREIGN KEY (message_id) REFERENCES messages (id) ON DELETE CASCADE,
    CONSTRAINT fk_signature_snapshots_owner
        FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX idx_signature_snapshots_owner_sender
    ON signature_snapshots (owner_id, sender_email);

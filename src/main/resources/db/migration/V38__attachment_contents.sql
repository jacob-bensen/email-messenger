-- Attachment bytes, kept apart from the metadata row so listing bubbles never
-- loads them. Files over the size cap keep metadata only (content_stored false).
CREATE TABLE attachment_contents (
    attachment_id BIGINT PRIMARY KEY,
    content       BYTEA  NOT NULL,
    CONSTRAINT fk_attachment_contents_attachment
        FOREIGN KEY (attachment_id) REFERENCES attachments (id) ON DELETE CASCADE
);

ALTER TABLE attachments ADD COLUMN content_stored BOOLEAN NOT NULL DEFAULT FALSE;

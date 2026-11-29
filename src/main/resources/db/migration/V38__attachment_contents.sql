-- Attachment bytes (docs/API.md §5.25). Kept apart from `attachments` so
-- list and conversation queries never read file contents. A row exists only
-- for attachments whose bytes were kept; those rows' `blob_ref` is 'db'.
CREATE TABLE attachment_contents (
    attachment_id BIGINT PRIMARY KEY,
    content       BYTEA  NOT NULL,
    CONSTRAINT fk_attachment_contents_attachment FOREIGN KEY (attachment_id)
        REFERENCES attachments (id) ON DELETE CASCADE
);

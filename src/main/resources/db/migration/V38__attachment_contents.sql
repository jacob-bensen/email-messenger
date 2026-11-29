-- Attachment bytes (docs/API.md §5.25). Kept out of `attachments` so the
-- timeline's metadata queries never pull file contents. A stored row's
-- `attachments.blob_ref` is set to 'db'; rows imported before this
-- migration keep a null blob_ref and stay name-only.
CREATE TABLE attachment_contents (
    attachment_id BIGINT PRIMARY KEY,
    content       BYTEA  NOT NULL,
    CONSTRAINT fk_attachment_contents_attachment
        FOREIGN KEY (attachment_id) REFERENCES attachments (id) ON DELETE CASCADE
);

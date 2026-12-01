-- Attachment bytes, one row per stored attachment (attachments.blob_ref = 'db'
-- marks the ones that have a row). Kept out of `attachments` so loading a
-- timeline's attachment metadata never reads the bytes.
CREATE TABLE attachment_contents (
    attachment_id BIGINT PRIMARY KEY,
    content       BYTEA  NOT NULL,
    CONSTRAINT fk_attachment_contents_attachment
        FOREIGN KEY (attachment_id) REFERENCES attachments (id) ON DELETE CASCADE
);

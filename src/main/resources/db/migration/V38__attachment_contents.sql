-- Attachment bytes, kept out of the attachments table so listing metadata
-- never loads them. content_stored says whether a row exists here.
ALTER TABLE attachments ADD COLUMN content_stored BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE attachment_contents (
    attachment_id BIGINT PRIMARY KEY,
    content       BYTEA  NOT NULL,
    CONSTRAINT fk_attachment_contents_attachment
        FOREIGN KEY (attachment_id) REFERENCES attachments (id) ON DELETE CASCADE
);

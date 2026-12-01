-- Attachment bytes live in their own table so loading attachment metadata
-- (timelines, filters) never reads them. A row exists only for attachments
-- whose bytes were stored (attachments.blob_ref = 'db').
CREATE TABLE attachment_contents (
    attachment_id BIGINT PRIMARY KEY,
    content       BYTEA NOT NULL,
    CONSTRAINT fk_attachment_contents_attachment
        FOREIGN KEY (attachment_id) REFERENCES attachments (id) ON DELETE CASCADE
);

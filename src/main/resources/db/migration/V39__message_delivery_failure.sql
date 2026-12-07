-- Set on an outbound message when a bounce report (RFC 3464 DSN) for it is
-- imported; both stay null while the message is only "sent".
ALTER TABLE messages ADD COLUMN delivery_failed_at TIMESTAMP;
ALTER TABLE messages ADD COLUMN delivery_error VARCHAR(500);

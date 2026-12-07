-- Set on an outbound message when a bounce (RFC 3464 delivery status
-- notification) reports it undeliverable; all null otherwise.
ALTER TABLE messages ADD COLUMN delivery_failed_at TIMESTAMP;
ALTER TABLE messages ADD COLUMN delivery_failed_recipients VARCHAR(2000);
ALTER TABLE messages ADD COLUMN delivery_failure_reason VARCHAR(500);

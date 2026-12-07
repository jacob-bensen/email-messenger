-- Set when a delivery report (RFC 3464 bounce) comes back for an outbound
-- message; null means no failure is known.
ALTER TABLE messages ADD COLUMN delivery_failed_at TIMESTAMP;
ALTER TABLE messages ADD COLUMN delivery_error VARCHAR(500);

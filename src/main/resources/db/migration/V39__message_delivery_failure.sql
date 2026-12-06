-- Set when a delivery status notification (bounce) for an outbound message
-- arrives: the bubble shows "Not delivered" with this reason.
ALTER TABLE messages ADD COLUMN delivery_failure TEXT;
ALTER TABLE messages ADD COLUMN delivery_failed_at TIMESTAMP;

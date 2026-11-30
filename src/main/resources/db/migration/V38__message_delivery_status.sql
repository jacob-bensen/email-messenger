-- Delivery state of messages sent from ConexusMail (docs/API.md §5.6):
-- SENT once SMTP accepted, DELIVERED when the Message-ID comes back through a
-- mailbox import, FAILED when a delivery status notification names it.
-- NULL for received mail and for sent mail recorded before this column.
ALTER TABLE messages ADD COLUMN delivery_status VARCHAR(16);
ALTER TABLE messages ADD COLUMN delivery_error VARCHAR(500);
ALTER TABLE messages ADD CONSTRAINT ck_messages_delivery_status
    CHECK (delivery_status IN ('SENT', 'DELIVERED', 'FAILED'));

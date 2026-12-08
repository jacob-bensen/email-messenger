-- Delivery state of mail the user sent through ConexusMail (docs/API.md §5.6):
-- SENT once the mail server accepted it, DELIVERED when a poll sees the same
-- Message-ID come back, FAILED when a bounce names it. NULL for received mail
-- and for the user's mail sent from other clients.
ALTER TABLE messages ADD COLUMN delivery_status VARCHAR(16);
ALTER TABLE messages ADD COLUMN delivery_error VARCHAR(300);
ALTER TABLE messages ADD CONSTRAINT chk_messages_delivery_status
    CHECK (delivery_status IN ('SENT', 'DELIVERED', 'FAILED'));

-- Sends since 2026-11-28 carry a generated <uuid@conexusmail.com> Message-ID;
-- those are the only outbound rows known to have gone out through the app.
UPDATE messages SET delivery_status = 'SENT'
 WHERE outbound AND message_id_header LIKE '%@conexusmail.com>';

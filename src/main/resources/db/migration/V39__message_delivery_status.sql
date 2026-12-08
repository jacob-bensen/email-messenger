-- Delivery state of outbound messages (API.md §5.6 `delivery`): SENT once the
-- mail server accepted it, FAILED when a bounce (DSN) for its Message-ID is
-- imported. NULL for received mail.
ALTER TABLE messages ADD COLUMN delivery_status VARCHAR(16);
ALTER TABLE messages ADD COLUMN delivery_error VARCHAR(1000);
ALTER TABLE messages ADD COLUMN delivery_failed_recipients VARCHAR(2000);

UPDATE messages SET delivery_status = 'SENT' WHERE outbound = TRUE;

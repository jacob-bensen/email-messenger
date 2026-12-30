-- Pictures in HTML mail load from the sender's server, which tells them the
-- message was opened. They wait until the user asks: per message, always from
-- one contact, or for all mail.
ALTER TABLE participants ADD COLUMN pictures_allowed BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE users ADD COLUMN load_pictures BOOLEAN NOT NULL DEFAULT FALSE;

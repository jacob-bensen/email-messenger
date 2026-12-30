-- Archiving and muting act on a whole conversation (API.md §5.28), but are
-- kept on its threads: a conversation has no row of its own, and its key
-- changes when the owner's addresses do. A conversation is archived while all
-- its threads are, and muted while any is.
ALTER TABLE email_threads ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE email_threads ADD COLUMN muted BOOLEAN NOT NULL DEFAULT FALSE;

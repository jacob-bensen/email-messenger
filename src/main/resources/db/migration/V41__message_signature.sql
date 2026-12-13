-- The signature extracted from each inbound message at import (HTML, already
-- sanitized), so signature history across conversations is read without
-- re-parsing message bodies (docs/API.md §5.6 signatureChanges, pastDetails).
-- NULL = not extracted yet (backfilled at startup); '' = no signature found.
ALTER TABLE messages ADD COLUMN signature TEXT;

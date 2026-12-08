-- A bounce (RFC 3464 delivery report) naming one of the user's outbound
-- messages marks it "Not delivered" (API.md §5.6 `delivery`).
ALTER TABLE messages ADD COLUMN delivery_failed_at TIMESTAMP;
ALTER TABLE messages ADD COLUMN delivery_error VARCHAR(500);

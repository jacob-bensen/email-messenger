-- The name the owner gave a contact (API.md §5.27), above display_name, which
-- stays the name read from mail. NULL = not renamed.
ALTER TABLE participants ADD COLUMN custom_name VARCHAR(100);

-- The name the owner typed for a contact (API.md §5.27), shown instead of
-- display_name, which stays the name read from mail. A column of its own so
-- an import running at the same time never writes over it.
ALTER TABLE participants ADD COLUMN given_name VARCHAR(100);

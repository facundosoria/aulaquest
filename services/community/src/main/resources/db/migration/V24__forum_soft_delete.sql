-- V24: deleted_at, set when staff deletes a forum without live posts.
-- The row stays so its soft-deleted posts keep their answers, edit history, reports and audit entries:
-- deleting the row would cascade over all of them. A forum with deleted_at leaves every read and write.
-- Existing rows stay NULL, so every current forum is still in use.
ALTER TABLE forums ADD COLUMN deleted_at TIMESTAMP WITH TIME ZONE NULL;

-- Cohort membership revalidation is moved off the accounting.events listener thread (Task #14242).
-- Orders at ITEM_PROVISIONED flag membership_check_pending = TRUE so the background worker claims them
-- and decides confirmation or rollback off-thread. A partial index keeps the pending set fast to query.
ALTER TABLE orders ADD COLUMN membership_check_pending BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX idx_orders_membership_check_pending ON orders (id) WHERE membership_check_pending = TRUE;

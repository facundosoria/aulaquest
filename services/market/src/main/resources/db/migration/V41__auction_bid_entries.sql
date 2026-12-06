-- A student who withdrew a bid may bid again when the auction allows it (allow_rebid_after_withdrawal, V40). Every
-- entry is its own bid row: a row is never reused, so each hold, its correlation and its withdrawn_at keep reading
-- one entry. V15 is not edited: it may already be applied.
--
-- hold_order_id is the Accounting order_id the row's hold is requested with. Accounting keeps one hold per account
-- and order_id whatever the status of the first one, so a re-entry needs an order_id of its own. The first entry of
-- a student keeps the auction id, the value every existing bid was held with, so the backfill is the auction id.
ALTER TABLE auction_bids ADD COLUMN hold_order_id UUID;
UPDATE auction_bids SET hold_order_id = auction_id;
ALTER TABLE auction_bids ALTER COLUMN hold_order_id SET NOT NULL;

-- One bid per student and auction no longer holds: the withdrawn rows are history. What must stay unique is the live
-- row, the one not withdrawn (the same partial-index style as uk_auction_bid_attempt_pending in V19).
ALTER TABLE auction_bids DROP CONSTRAINT uk_auction_bid_auction_student;
CREATE UNIQUE INDEX uk_auction_bid_live_student ON auction_bids (auction_id, student_id) WHERE withdrawn_at IS NULL;

-- findByHoldOrderIdAndStudentId (the owner of an ITEM_CREDITED / ITEM_CREDIT_FAILED reference) returns one row and relies
-- on this: a student has one entry per order id, while the first-entry order id (the auction id) is shared by the
-- students of an auction. Existing rows satisfy it: they were unique per (auction_id, student_id) and hold_order_id is
-- the auction id.
CREATE UNIQUE INDEX uk_auction_bid_hold_order_student ON auction_bids (hold_order_id, student_id);

-- The partial index above covers only the live row. The latest-entry lookup (findLatestBid) also reads withdrawn rows by
-- (auction_id, student_id), which no other index covers once the old unique constraint is gone.
CREATE INDEX idx_auction_bid_auction_student ON auction_bids (auction_id, student_id);

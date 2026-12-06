-- US #8397 Task #8417: closing of expired auctions. Additive only; V12-V16 are
-- not edited because they may already be applied.

-- Moment the closing job ended the bidding; NULL until then, and for every
-- auction that existed before this version (none of them was closed).
ALTER TABLE auctions ADD COLUMN closed_at TIMESTAMP(6) WITHOUT TIME ZONE;

-- The closing sweep looks for OPEN auctions of every course whose ends_at was
-- reached, oldest first. idx_auction_course_status_end leads with course_id,
-- so it cannot serve that global scan; this partial index only holds the OPEN
-- rows and stays small as auctions close.
CREATE INDEX idx_auction_open_end ON auctions (ends_at, id) WHERE status = 'OPEN';

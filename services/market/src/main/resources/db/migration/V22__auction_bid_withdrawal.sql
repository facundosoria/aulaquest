-- US-8395 / Task-8413: voluntary withdrawal of a confirmed auction bid.
-- V15 and V19 are not edited: they may already be applied. Both closed
-- vocabularies are widened here.
--
-- auction_bids.status gains WITHDRAWN, the state a confirmed bid enters when
-- the student withdraws it. It is the pending-refund state: the bid keeps its
-- hold until the release answer arrives and then moves to RELEASED.
ALTER TABLE auction_bids DROP CONSTRAINT IF EXISTS chk_auction_bid_status;

ALTER TABLE auction_bids ADD CONSTRAINT chk_auction_bid_status CHECK (status IN (
    'HOLD_REQUESTED', 'ACTIVE', 'OUTBID', 'WINNING', 'RELEASED', 'REJECTED', 'WITHDRAWN'
));

-- auction_bid_exclusions.reason gains WITHDRAWN, the reason recorded when the
-- student withdraws: it stops the same student from bidding again in the same
-- auction, exactly as UNENROLLED does for an unenrolled one.
ALTER TABLE auction_bid_exclusions DROP CONSTRAINT IF EXISTS chk_auction_bid_exclusion_reason;

ALTER TABLE auction_bid_exclusions ADD CONSTRAINT chk_auction_bid_exclusion_reason
    CHECK (reason IN ('UNENROLLED', 'WITHDRAWN'));

-- Moment the student withdrew the bid, the marker a repeated withdrawal
-- replays on: NULL for every bid that was not withdrawn, including the bids
-- that existed before this version.
ALTER TABLE auction_bids ADD COLUMN IF NOT EXISTS withdrawn_at TIMESTAMP(6) WITHOUT TIME ZONE;

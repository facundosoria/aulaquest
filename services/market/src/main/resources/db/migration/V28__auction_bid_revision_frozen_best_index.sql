-- US #8396 T01 / Task #8415: serves the frozen best bid of the final phase
-- (equality on auction_id, range on confirmed_at). Additive only; V19 is not edited.
CREATE INDEX idx_auction_bid_revision_auction_confirmed ON auction_bid_revisions (auction_id, confirmed_at);

-- US #8397 Task #8419: a HOLD_RELEASED seen for the hold of an auction bid,
-- kept whether or not the bid's loser release step exists yet. An Accounting
-- release (deactivation, expiry) can arrive before the settlement is
-- registered; this record lets the dispatcher confirm the step from it
-- instead of sending a second release. One row per hold: the first
-- observation is kept. Bid statuses are not touched by this table.
CREATE TABLE auction_hold_release_observations (
    hold_id     VARCHAR(100)                   PRIMARY KEY,
    bid_id      BIGINT                         NOT NULL,
    event_id    UUID                           NOT NULL,
    reason      VARCHAR(100),
    observed_at TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT fk_auction_hold_release_observation_bid FOREIGN KEY (bid_id) REFERENCES auction_bids (id)
);

-- DEC-048: an auction may make its losing bids pay their full hold. Chosen by the professor, false by default and
-- immutable once the auction opened (entity guard); existing auctions keep releasing their losers.
ALTER TABLE auctions ADD COLUMN losing_bids_pay BOOLEAN NOT NULL DEFAULT FALSE;

-- DEC-048: such an auction registers one LOSER_CHARGE step per losing bid instead of a LOSER_RELEASE. Like a release,
-- a charge names a losing bid, so it must not reference the winner nor count as the auction's single winner step.
-- PostgreSQL cannot change the expression of a generated column: drop the foreign key and the column, then recreate
-- both with the new expression, and recreate the partial unique index with the same predicate.
ALTER TABLE auction_settlement_steps DROP CONSTRAINT fk_auction_settlement_step_winner;
DROP INDEX uk_auction_settlement_step_winner;
ALTER TABLE auction_settlement_steps DROP COLUMN winner_bid_ref;

ALTER TABLE auction_settlement_steps ADD COLUMN winner_bid_ref BIGINT GENERATED ALWAYS AS (
    CASE WHEN step_type NOT IN ('LOSER_RELEASE', 'LOSER_CHARGE') THEN bid_id END
) STORED;

ALTER TABLE auction_settlement_steps ADD CONSTRAINT fk_auction_settlement_step_winner
    FOREIGN KEY (auction_id, winner_bid_ref) REFERENCES auction_winner_resolutions (auction_id, winning_bid_id);

CREATE UNIQUE INDEX uk_auction_settlement_step_winner
    ON auction_settlement_steps (auction_id, step_type) WHERE step_type NOT IN ('LOSER_RELEASE', 'LOSER_CHARGE');

ALTER TABLE auction_settlement_steps DROP CONSTRAINT chk_auction_settlement_step_type;

ALTER TABLE auction_settlement_steps ADD CONSTRAINT chk_auction_settlement_step_type CHECK (step_type IN (
    'ITEM_CREDIT', 'LEDGER_CONFIRM', 'LOSER_RELEASE', 'LOSER_CHARGE'
));

-- A losing bid whose hold was confirmed (charged) ends CHARGED; the winner stays WINNING.
ALTER TABLE auction_bids DROP CONSTRAINT IF EXISTS chk_auction_bid_status;

ALTER TABLE auction_bids ADD CONSTRAINT chk_auction_bid_status CHECK (status IN (
    'HOLD_REQUESTED', 'ACTIVE', 'OUTBID', 'WINNING', 'RELEASED', 'REJECTED', 'WITHDRAWN', 'CHARGED'
));

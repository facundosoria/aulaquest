-- US #11436 T01 (Task #11961, DEC-038): minimal auction bid, the AUCTION_BID
-- aggregate of the hold saga with a Long identity, and winner_bid_id moved
-- from UUID to BIGINT referencing it. V12 is not edited: it may be applied.
CREATE TABLE auction_bids (
    id              BIGSERIAL PRIMARY KEY,
    auction_id      UUID                           NOT NULL,
    course_id       VARCHAR(100)                   NOT NULL,
    student_id      VARCHAR(100)                   NOT NULL,
    amount          NUMERIC(19, 2)                 NOT NULL,
    hold_id         VARCHAR(100),
    hold_expires_at TIMESTAMP(6) WITHOUT TIME ZONE,
    status          VARCHAR(30)                    NOT NULL,
    version         BIGINT                         NOT NULL DEFAULT 0,
    created_at      TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    updated_at      TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT fk_auction_bid_auction FOREIGN KEY (auction_id) REFERENCES auctions (id),
    CONSTRAINT uk_auction_bid_auction_student UNIQUE (auction_id, student_id),
    CONSTRAINT uk_auction_bid_id_auction UNIQUE (id, auction_id),
    CONSTRAINT chk_auction_bid_amount_positive CHECK (amount > 0),
    CONSTRAINT chk_auction_bid_status CHECK (status IN (
        'HOLD_REQUESTED', 'ACTIVE', 'OUTBID', 'WINNING', 'RELEASED', 'REJECTED'
    ))
);

-- Unique, so resolving an uncorrelated hold event by hold_id finds at most one
-- bid; NULLs (hold not granted yet) do not collide.
CREATE UNIQUE INDEX idx_auction_bid_hold_id ON auction_bids (hold_id);

-- No bid existed before this version, so no stored UUID can name one. The
-- composite key makes the winner a bid of the same auction; a NULL winner is
-- not checked.
ALTER TABLE auctions ALTER COLUMN winner_bid_id TYPE BIGINT USING NULL::BIGINT;
ALTER TABLE auctions ADD CONSTRAINT fk_auction_winner_bid
    FOREIGN KEY (winner_bid_id, id) REFERENCES auction_bids (id, auction_id);

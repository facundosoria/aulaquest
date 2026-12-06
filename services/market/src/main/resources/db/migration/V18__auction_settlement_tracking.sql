-- US #8397 Task #12132: winner resolution of an auction, recorded once with
-- the evidence of its tie-break (DEC-014). The auction id is the primary key,
-- so a retried or concurrent evaluation can never store a second winner.
-- The composite key makes the winner a bid of the same auction.
CREATE TABLE auction_winner_resolutions (
    auction_id        UUID PRIMARY KEY,
    winning_bid_id    BIGINT                         NOT NULL,
    top_amount        NUMERIC(19, 2)                 NOT NULL,
    candidate_count   INTEGER                        NOT NULL,
    rule              VARCHAR(40)                    NOT NULL,
    drawn_value       INTEGER,
    resolved_at       TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    -- Set once, when the whole settlement step set is registered.
    settlement_registered_at TIMESTAMP(6) WITHOUT TIME ZONE,
    CONSTRAINT fk_auction_winner_resolution_auction FOREIGN KEY (auction_id) REFERENCES auctions (id),
    CONSTRAINT fk_auction_winner_resolution_bid
        FOREIGN KEY (winning_bid_id, auction_id) REFERENCES auction_bids (id, auction_id),
    -- Target of the winner steps' foreign key.
    CONSTRAINT uk_auction_winner_resolution_winner UNIQUE (auction_id, winning_bid_id),
    CONSTRAINT chk_auction_winner_resolution_top_amount CHECK (top_amount > 0),
    CONSTRAINT chk_auction_winner_resolution_candidates CHECK (candidate_count >= 1),
    -- A draw happens exactly when there is a tie, and its value names a candidate.
    CONSTRAINT chk_auction_winner_resolution_draw CHECK (
        (candidate_count = 1 AND drawn_value IS NULL)
        OR (candidate_count > 1 AND drawn_value IS NOT NULL
            AND drawn_value >= 0 AND drawn_value < candidate_count)
    )
);

-- Ordered candidates of the resolution; position is the face of the die. The
-- composite key keeps every candidate a bid of the resolved auction, so the
-- evidence can never name a bid of another auction.
CREATE TABLE auction_winner_candidates (
    auction_id UUID    NOT NULL,
    bid_id     BIGINT  NOT NULL,
    position   INTEGER NOT NULL,
    CONSTRAINT pk_auction_winner_candidate PRIMARY KEY (auction_id, position),
    CONSTRAINT uk_auction_winner_candidate_bid UNIQUE (auction_id, bid_id),
    CONSTRAINT fk_auction_winner_candidate_resolution
        FOREIGN KEY (auction_id) REFERENCES auction_winner_resolutions (auction_id),
    CONSTRAINT fk_auction_winner_candidate_bid
        FOREIGN KEY (bid_id, auction_id) REFERENCES auction_bids (id, auction_id),
    CONSTRAINT chk_auction_winner_candidate_position CHECK (position >= 0)
);

-- Settlement progress per step and per bid, so a settlement resumes without
-- repeating a confirmed effect. Every step names the bid it settles: the item
-- credit and the ledger confirmation the winning bid, each release its losing
-- bid; the composite key keeps that bid inside the same auction. Step order
-- and retry policy are not ratified, so neither is encoded here.
CREATE TABLE auction_settlement_steps (
    id               BIGSERIAL PRIMARY KEY,
    auction_id       UUID                           NOT NULL,
    bid_id           BIGINT                         NOT NULL,
    step_type        VARCHAR(30)                    NOT NULL,
    status           VARCHAR(30)                    NOT NULL,
    attempts         INTEGER                        NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMP(6) WITHOUT TIME ZONE,
    last_error       VARCHAR(500),
    hold_id          VARCHAR(100),
    command_event_id UUID,
    answer_event_id  UUID,
    confirmed_at     TIMESTAMP(6) WITHOUT TIME ZONE,
    version          BIGINT                         NOT NULL DEFAULT 0,
    created_at       TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    updated_at       TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    -- The bid of a winner step, NULL for a release: its foreign key makes every
    -- winner step name the resolved winner of the same auction.
    winner_bid_ref   BIGINT GENERATED ALWAYS AS (
        CASE WHEN step_type <> 'LOSER_RELEASE' THEN bid_id END
    ) STORED,
    CONSTRAINT fk_auction_settlement_step_winner FOREIGN KEY (auction_id, winner_bid_ref)
        REFERENCES auction_winner_resolutions (auction_id, winning_bid_id),
    CONSTRAINT fk_auction_settlement_step_auction FOREIGN KEY (auction_id) REFERENCES auctions (id),
    CONSTRAINT fk_auction_settlement_step_bid
        FOREIGN KEY (bid_id, auction_id) REFERENCES auction_bids (id, auction_id),
    CONSTRAINT uk_auction_settlement_step_bid UNIQUE (auction_id, step_type, bid_id),
    CONSTRAINT chk_auction_settlement_step_type CHECK (step_type IN (
        'ITEM_CREDIT', 'LEDGER_CONFIRM', 'LOSER_RELEASE'
    )),
    CONSTRAINT chk_auction_settlement_step_status CHECK (status IN (
        'PENDING', 'IN_FLIGHT', 'CONFIRMED', 'FAILED'
    )),
    CONSTRAINT chk_auction_settlement_step_attempts CHECK (attempts >= 0),
    -- Only a confirmed step carries a confirmation moment, and a confirmation
    -- needs a sent command and the event id of its positive answer.
    CONSTRAINT chk_auction_settlement_step_confirmed CHECK (
        (status = 'CONFIRMED') = (confirmed_at IS NOT NULL)
        AND (status <> 'CONFIRMED' OR (answer_event_id IS NOT NULL AND attempts > 0))
    )
);

-- One item credit and one ledger confirmation per auction, whatever the bid;
-- releases are one per losing bid through uk_auction_settlement_step_bid.
CREATE UNIQUE INDEX uk_auction_settlement_step_winner
    ON auction_settlement_steps (auction_id, step_type) WHERE step_type <> 'LOSER_RELEASE';

-- Unresolved steps only: due retries, and pending ones by type and age.
CREATE INDEX idx_auction_settlement_step_due
    ON auction_settlement_steps (next_attempt_at) WHERE status <> 'CONFIRMED';
CREATE INDEX idx_auction_settlement_step_pending_age
    ON auction_settlement_steps (step_type, created_at) WHERE status <> 'CONFIRMED';

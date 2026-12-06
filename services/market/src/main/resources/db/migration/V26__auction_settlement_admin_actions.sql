-- US #8397 Task #8419 (decision D2.4): audit of the administrator's decisions on
-- an auction whose settlement failed. One row per decision that changed
-- something: who, what, the auction state before and after, and how many steps
-- it touched. A cancellation is recorded once per auction, and its row is also
-- the mark that tells the loser release machinery to release every hold with
-- the AUCTION_CANCELLED reason instead of AUCTION_LOST.
CREATE TABLE auction_settlement_admin_actions (
    id             BIGSERIAL PRIMARY KEY,
    auction_id     UUID                           NOT NULL,
    action         VARCHAR(30)                    NOT NULL,
    actor_id       VARCHAR(100)                   NOT NULL,
    status_before  VARCHAR(30)                    NOT NULL,
    status_after   VARCHAR(30)                    NOT NULL,
    affected_steps INTEGER                        NOT NULL,
    created_at     TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT fk_auction_settlement_admin_action_auction FOREIGN KEY (auction_id) REFERENCES auctions (id),
    CONSTRAINT chk_auction_settlement_admin_action CHECK (action IN ('RETRY', 'CANCEL')),
    CONSTRAINT chk_auction_settlement_admin_action_steps CHECK (affected_steps >= 0)
);

-- At most one cancellation per auction (PostgreSQL only; the H2 schema is generated).
CREATE UNIQUE INDEX uk_auction_settlement_admin_cancel
    ON auction_settlement_admin_actions (auction_id) WHERE action = 'CANCEL';

CREATE INDEX idx_auction_settlement_admin_action_auction
    ON auction_settlement_admin_actions (auction_id, created_at);

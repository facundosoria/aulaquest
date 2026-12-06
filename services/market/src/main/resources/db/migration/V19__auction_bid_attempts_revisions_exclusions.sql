-- US #8395 / Taiga #8411: idempotent bid requests, confirmed revision
-- history and bidding exclusions. V15 remains immutable.
CREATE TABLE auction_bid_attempts (
    id                     BIGSERIAL PRIMARY KEY,
    auction_id             UUID                           NOT NULL,
    student_id             VARCHAR(100)                   NOT NULL,
    bid_id                 BIGINT,
    requested_total_amount NUMERIC(19, 2)                 NOT NULL,
    idempotency_key        VARCHAR(100)                   NOT NULL,
    request_fingerprint    VARCHAR(64)                    NOT NULL,
    status                 VARCHAR(30)                    NOT NULL,
    version                BIGINT                         NOT NULL DEFAULT 0,
    created_at             TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    updated_at             TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT fk_auction_bid_attempt_auction FOREIGN KEY (auction_id) REFERENCES auctions (id),
    CONSTRAINT fk_auction_bid_attempt_bid FOREIGN KEY (bid_id, auction_id)
        REFERENCES auction_bids (id, auction_id),
    CONSTRAINT uk_auction_bid_attempt_idempotency UNIQUE (auction_id, student_id, idempotency_key),
    CONSTRAINT chk_auction_bid_attempt_amount_positive CHECK (requested_total_amount > 0),
    CONSTRAINT chk_auction_bid_attempt_status CHECK (status IN ('PENDING', 'CONFIRMED', 'REJECTED'))
);

-- PostgreSQL partial uniqueness permits history while allowing only one
-- request in flight for a student within an auction.
CREATE UNIQUE INDEX uk_auction_bid_attempt_pending
    ON auction_bid_attempts (auction_id, student_id) WHERE status = 'PENDING';

CREATE TABLE auction_bid_revisions (
    id                     BIGSERIAL PRIMARY KEY,
    bid_id                 BIGINT                         NOT NULL,
    auction_id             UUID                           NOT NULL,
    originating_attempt_id BIGINT                         NOT NULL,
    revision_sequence      BIGINT                         NOT NULL,
    confirmed_total_amount NUMERIC(19, 2)                 NOT NULL,
    confirmed_at           TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT fk_auction_bid_revision_bid FOREIGN KEY (bid_id, auction_id)
        REFERENCES auction_bids (id, auction_id),
    CONSTRAINT fk_auction_bid_revision_attempt FOREIGN KEY (originating_attempt_id)
        REFERENCES auction_bid_attempts (id),
    CONSTRAINT uk_auction_bid_revision_sequence UNIQUE (bid_id, revision_sequence),
    CONSTRAINT uk_auction_bid_revision_attempt UNIQUE (originating_attempt_id),
    CONSTRAINT chk_auction_bid_revision_sequence_positive CHECK (revision_sequence > 0),
    CONSTRAINT chk_auction_bid_revision_amount_positive CHECK (confirmed_total_amount > 0)
);

CREATE TABLE auction_bid_exclusions (
    id          BIGSERIAL PRIMARY KEY,
    auction_id  UUID                           NOT NULL,
    student_id  VARCHAR(100)                   NOT NULL,
    reason      VARCHAR(30)                    NOT NULL,
    excluded_at TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT fk_auction_bid_exclusion_auction FOREIGN KEY (auction_id) REFERENCES auctions (id),
    CONSTRAINT uk_auction_bid_exclusion_student UNIQUE (auction_id, student_id),
    CONSTRAINT chk_auction_bid_exclusion_reason CHECK (reason IN ('UNENROLLED'))
);

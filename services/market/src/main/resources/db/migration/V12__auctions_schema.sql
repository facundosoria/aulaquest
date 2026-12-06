-- US #5347 T01: typed auction persistence and independent delivery snapshot.
-- Additive only; existing tables and rows remain unchanged.
CREATE TABLE auctions (
    id UUID NOT NULL PRIMARY KEY,
    course_id VARCHAR(100) NOT NULL,
    created_by VARCHAR(100) NOT NULL,
    source_offer_id BIGINT NOT NULL,
    snapshot_frozen BOOLEAN NOT NULL,
    mode VARCHAR(20) NOT NULL CHECK (mode IN ('VISIBLE', 'BLIND')),
    status VARCHAR(30) NOT NULL CHECK (status IN (
        'DRAFT', 'SCHEDULED', 'OPEN', 'CANCELLED', 'MARKED_DESERTED',
        'EVALUATING_WINNER', 'CREDITING_ITEM', 'CONFIRMING_LEDGER',
        'RELEASING_LOSERS', 'CLOSED', 'FAILED_SETTLEMENT'
    )),
    scheduled_start_at TIMESTAMP(6) WITHOUT TIME ZONE,
    starts_at TIMESTAMP(6) WITHOUT TIME ZONE,
    ends_at TIMESTAMP(6) WITHOUT TIME ZONE,
    final_phase_minutes INTEGER,
    base_amount NUMERIC(19, 2),
    min_increment NUMERIC(19, 2),
    winner_bid_id UUID,
    final_amount NUMERIC(19, 2),
    version BIGINT,
    created_at TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    updated_at TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    item_source_offer_id BIGINT,
    item_template_id VARCHAR(50),
    item_name VARCHAR(150),
    item_description VARCHAR(500),
    item_type VARCHAR(30) CHECK (item_type IN ('SHIELD', 'BOOST_XP', 'BOOST_COINS', 'LIFE')),
    item_charges INTEGER,
    item_applicable_challenges VARCHAR(30) CHECK (item_applicable_challenges IN (
        'ALL', 'THEORETICAL_ONLY', 'PRACTICAL_ONLY', 'NO_EXAMS'
    )),
    item_multiplier NUMERIC(4, 2),
    item_boost_mode VARCHAR(20) CHECK (item_boost_mode IN ('TTL', 'PER_EXAM')),
    item_duration_minutes INTEGER,
    item_attempts INTEGER,
    item_consumption_rule VARCHAR(30) CHECK (item_consumption_rule IN (
        'ALWAYS_CONSUME', 'CONSUME_ON_PASS_ONLY'
    )),
    item_lives_granted INTEGER
);

CREATE INDEX idx_auction_course_status_end ON auctions (course_id, status, ends_at, id);

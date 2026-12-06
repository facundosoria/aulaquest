-- Earlier facts that count against one NORMAL non-exam attempt, frozen when it opens
-- (plan xp-retry-penalty-engine, D5). A FAILED_ATTEMPT row names a failure of the same series;
-- a RECOVERY row names a passed recovery that resolved a depletion caused by that series.
CREATE TABLE attempt_xp_penalty_source (
    id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES attempt (id),
    kind VARCHAR(20) NOT NULL,
    source_attempt_id UUID NOT NULL REFERENCES attempt (id),
    outcome VARCHAR(20),
    life_lost BOOLEAN,
    depletion_id UUID REFERENCES attempt_life_depletion (event_id),
    position INTEGER NOT NULL,
    CONSTRAINT chk_attempt_xp_penalty_source_kind CHECK (kind IN ('FAILED_ATTEMPT', 'RECOVERY')),
    CONSTRAINT chk_attempt_xp_penalty_source_outcome
        CHECK (outcome IS NULL OR outcome IN ('FAILED', 'ABANDONED', 'EXPIRED')),
    CONSTRAINT uq_attempt_xp_penalty_source_position UNIQUE (attempt_id, kind, position)
);

-- TRUE when the opening froze the sources, even with zero rows; NULL on legacy rows,
-- which pay no penalty.
ALTER TABLE attempt ADD COLUMN xp_penalty_sources_frozen BOOLEAN;

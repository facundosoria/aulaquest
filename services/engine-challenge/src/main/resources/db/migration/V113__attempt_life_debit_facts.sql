-- Facts the retry XP penalty counts (plan xp-retry-penalty-engine, D3 and D4).
-- life_debit_requested mirrors subtract_live of the closure; NULL on legacy rows means unknown.
ALTER TABLE attempt ADD COLUMN life_debit_requested BOOLEAN;

-- A confirmed CHALLENGE_DEDUCT debit after which the student had zero lives.
-- event_id is the Accounting LIFE_DEBITED identity and deduplicates redeliveries.
CREATE TABLE attempt_life_depletion (
    event_id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES attempt (id),
    organization_id UUID NOT NULL,
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    debited_at TIMESTAMP WITH TIME ZONE NOT NULL,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reversed BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX idx_attempt_life_depletion_student
    ON attempt_life_depletion (organization_id, student_id, course_id, debited_at DESC);
CREATE INDEX idx_attempt_life_depletion_attempt ON attempt_life_depletion (attempt_id);

-- The depletion a RECOVERY attempt resolves, frozen when it opens.
ALTER TABLE attempt ADD COLUMN depletion_id UUID REFERENCES attempt_life_depletion (event_id);

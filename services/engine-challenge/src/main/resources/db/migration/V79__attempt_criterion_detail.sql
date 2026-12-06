-- Public detail of the practical rubric criterion reported with CHALLENGE_CORRECTED:
-- what the student is shown to understand the criterion, its minimum and how its weight applies.
ALTER TABLE attempt_criterion_score
    ADD COLUMN description      TEXT,
    ADD COLUMN source           VARCHAR(20),
    ADD COLUMN effective_weight NUMERIC,
    ADD COLUMN not_applicable   BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN minimum          NUMERIC,
    ADD COLUMN minimum_met      BOOLEAN,
    ADD COLUMN feedback         TEXT;

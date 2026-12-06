-- Practical rubric breakdown reported with CHALLENGE_CORRECTED (implementacion_artefacto.md, M2):
-- unconstrained NUMERIC keeps the exact contribution score * weight / 100; quality rounds the sum once.
CREATE TABLE attempt_criterion_score (
    id            UUID          PRIMARY KEY,
    attempt_id    UUID          NOT NULL REFERENCES attempt (id),
    criterion_id  VARCHAR(100)  NOT NULL,
    label         VARCHAR(255),
    weight        NUMERIC       NOT NULL,
    score         NUMERIC       NOT NULL,
    contribution  NUMERIC       NOT NULL,
    created_at    TIMESTAMP     NOT NULL,
    CONSTRAINT uq_attempt_criterion_score UNIQUE (attempt_id, criterion_id),
    CONSTRAINT chk_attempt_criterion_score_weight CHECK (weight > 0),
    CONSTRAINT chk_attempt_criterion_score_score CHECK (score >= 0 AND score <= 100),
    CONSTRAINT chk_attempt_criterion_score_contribution CHECK (contribution >= 0)
);

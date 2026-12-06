-- Experience breakdown of a closed attempt: the rubric rows the XP was split into and
-- the modifiers that moved it afterwards. Both parts are frozen at closure so the award
-- stays explainable after the reward rules change.
CREATE TABLE attempt_experience_row (
    id          UUID          PRIMARY KEY,
    attempt_id  UUID          NOT NULL REFERENCES attempt (id),
    row_id      VARCHAR(120)  NOT NULL,
    xp_awarded  NUMERIC(10,2) NOT NULL,
    position    INTEGER       NOT NULL,
    CONSTRAINT uq_attempt_experience_row UNIQUE (attempt_id, row_id),
    CONSTRAINT uq_attempt_experience_row_position UNIQUE (attempt_id, position),
    CONSTRAINT chk_attempt_experience_row_xp CHECK (xp_awarded >= 0)
);

CREATE TABLE attempt_experience_modifier (
    id              UUID         PRIMARY KEY,
    attempt_id      UUID         NOT NULL REFERENCES attempt (id),
    type            VARCHAR(30)  NOT NULL,
    ai_usage_score  NUMERIC(5,2),
    effect          VARCHAR(40),
    multiplier      NUMERIC(6,2),
    bonus_xp        INTEGER      NOT NULL,
    position        INTEGER      NOT NULL,
    CONSTRAINT uq_attempt_experience_modifier_position UNIQUE (attempt_id, position),
    CONSTRAINT chk_attempt_experience_modifier_type
        CHECK (type IN ('AI_ADJUSTMENT', 'CAP', 'ITEM_XP_BOOST')),
    CONSTRAINT chk_attempt_experience_modifier_shape CHECK (
        (type = 'AI_ADJUSTMENT' AND ai_usage_score IS NOT NULL AND effect IS NULL AND multiplier IS NULL)
     OR (type = 'CAP' AND ai_usage_score IS NULL AND effect IS NULL AND multiplier IS NULL)
     OR (type = 'ITEM_XP_BOOST' AND effect IS NOT NULL AND multiplier IS NOT NULL AND ai_usage_score IS NULL)
    )
);

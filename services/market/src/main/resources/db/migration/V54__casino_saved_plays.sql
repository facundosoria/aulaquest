-- Casino saved plays: student-owned reusable bet presets per course and game ("Mis jugadas").
-- Additive only; no existing table changes. Delete is physical (personal preference, not an audit record).
CREATE TABLE casino_saved_plays (
    id              BIGSERIAL PRIMARY KEY,
    organization_id UUID                           NOT NULL,
    course_id       VARCHAR(100)                   NOT NULL,
    student_id      VARCHAR(100)                   NOT NULL,
    game            VARCHAR(30)                    NOT NULL,
    name            VARCHAR(40)                    NOT NULL,
    -- Lower-case normalized name used to enforce case-insensitive uniqueness per owner, course and game.
    name_key        VARCHAR(80)                    NOT NULL,
    -- Game bet preset as JSON text; its shape depends on the game.
    payload         TEXT                           NOT NULL,
    version         BIGINT                         NOT NULL DEFAULT 0,
    created_at      TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    updated_at      TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT uk_casino_saved_play_name UNIQUE (organization_id, course_id, student_id, game, name_key),
    CONSTRAINT chk_casino_saved_play_game CHECK (game IN ('ROULETTE', 'BLACKJACK')),
    CONSTRAINT chk_casino_saved_play_version CHECK (version >= 0)
);

CREATE INDEX idx_casino_saved_play_owner
    ON casino_saved_plays (organization_id, course_id, student_id, game, updated_at DESC);

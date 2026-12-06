-- Casino phase 1 (base and roulette): rooms, course bank, sessions with chips, rounds and their actions.
-- Additive only; no existing table changes. Coins and chips are whole numbers (one chip = one coin).
-- Rounds, actions and bank movements are an append-only log for the professor: never updated or deleted.
CREATE TABLE casino_rooms (
    id                   BIGSERIAL PRIMARY KEY,
    organization_id      UUID                           NOT NULL,
    course_id            VARCHAR(100)                   NOT NULL,
    game                 VARCHAR(30)                    NOT NULL,
    name                 VARCHAR(150)                   NOT NULL,
    status               VARCHAR(30)                    NOT NULL,
    deleted              BOOLEAN                        NOT NULL DEFAULT FALSE,
    version              BIGINT                         NOT NULL DEFAULT 0,
    -- Local opening hours; both empty means always open.
    opens_at             TIME WITHOUT TIME ZONE,
    closes_at            TIME WITHOUT TIME ZONE,
    sessions_per_day     INTEGER                        NOT NULL,
    turn_timeout_seconds INTEGER                        NOT NULL,
    idle_timeout_seconds INTEGER                        NOT NULL,
    -- Game parameters as JSON text; their shape depends on the game.
    config               TEXT                           NOT NULL,
    created_at           TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    updated_at           TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT uk_casino_room_id_organization UNIQUE (id, organization_id),
    CONSTRAINT chk_casino_room_game CHECK (game IN ('ROULETTE', 'BLACKJACK', 'TRUCO')),
    CONSTRAINT chk_casino_room_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'PAUSED')),
    CONSTRAINT chk_casino_room_sessions_per_day CHECK (sessions_per_day > 0),
    CONSTRAINT chk_casino_room_turn_timeout CHECK (turn_timeout_seconds > 0),
    CONSTRAINT chk_casino_room_idle_timeout CHECK (idle_timeout_seconds > 0)
);

CREATE INDEX idx_casino_room_course ON casino_rooms (organization_id, course_id, game, status, deleted);

-- One bank and per-student limits per course. The bank never goes negative and never reserves more than it
-- holds: the reservation of the maximum payout of a bet is an atomic update guarded by these checks.
CREATE TABLE casino_course_configs (
    id               BIGSERIAL PRIMARY KEY,
    organization_id  UUID                           NOT NULL,
    course_id        VARCHAR(100)                   NOT NULL,
    bank_budget      BIGINT                         NOT NULL,
    bank_balance     BIGINT                         NOT NULL DEFAULT 0,
    bank_reserved    BIGINT                         NOT NULL DEFAULT 0,
    refill_period    VARCHAR(30)                    NOT NULL,
    last_refill_at   TIMESTAMP(6) WITHOUT TIME ZONE,
    -- Empty means no limit.
    max_net_win_day  BIGINT,
    max_net_win_week BIGINT,
    version          BIGINT                         NOT NULL DEFAULT 0,
    created_at       TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT uk_casino_course_config_course UNIQUE (organization_id, course_id),
    CONSTRAINT chk_casino_config_budget CHECK (bank_budget >= 0),
    CONSTRAINT chk_casino_config_balance CHECK (bank_balance >= 0),
    CONSTRAINT chk_casino_config_reserved CHECK (bank_reserved >= 0 AND bank_reserved <= bank_balance),
    CONSTRAINT chk_casino_config_refill_period CHECK (refill_period IN ('WEEK', 'COHORT')),
    CONSTRAINT chk_casino_config_max_net_win_day CHECK (max_net_win_day > 0),
    CONSTRAINT chk_casino_config_max_net_win_week CHECK (max_net_win_week > 0)
);

CREATE TABLE casino_sessions (
    id               BIGSERIAL PRIMARY KEY,
    organization_id  UUID                           NOT NULL,
    -- Session identifier shared with Accounting (hold order and GAME_PAYOUT_CREDIT session_id).
    external_id      UUID                           NOT NULL,
    course_id        VARCHAR(100)                   NOT NULL,
    room_id          BIGINT                         NOT NULL,
    student_id       VARCHAR(100)                   NOT NULL,
    status           VARCHAR(30)                    NOT NULL,
    buy_in           BIGINT                         NOT NULL,
    chips            BIGINT                         NOT NULL,
    hold_id          VARCHAR(100),
    close_reason     VARCHAR(30),
    -- Copy of the room parameters the session started with, as JSON text.
    room_snapshot    TEXT                           NOT NULL,
    payout_amount    BIGINT,
    payout_event_id  UUID,
    payout_failure_reason VARCHAR(100),
    payout_attempts  INTEGER                        NOT NULL DEFAULT 0,
    last_activity_at TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    closed_at        TIMESTAMP(6) WITHOUT TIME ZONE,
    version          BIGINT                         NOT NULL DEFAULT 0,
    created_at       TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT uk_casino_session_external_id UNIQUE (external_id),
    CONSTRAINT uk_casino_session_id_organization UNIQUE (id, organization_id),
    CONSTRAINT fk_casino_session_room FOREIGN KEY (room_id, organization_id)
        REFERENCES casino_rooms (id, organization_id),
    CONSTRAINT chk_casino_session_status CHECK (status IN (
        'PENDING_HOLD', 'PENDING_DEBIT', 'ACTIVE', 'PAYOUT_PENDING', 'PAYOUT_FAILED', 'CLOSED', 'REJECTED'
    )),
    CONSTRAINT chk_casino_session_close_reason CHECK (close_reason IN (
        'CASH_OUT', 'BUSTED', 'IDLE', 'ROOM_PAUSED', 'UNENROLLED', 'COURSE_ARCHIVED'
    )),
    CONSTRAINT chk_casino_session_buy_in CHECK (buy_in > 0),
    CONSTRAINT chk_casino_session_chips CHECK (chips >= 0),
    CONSTRAINT chk_casino_session_payout_amount CHECK (payout_amount >= 0),
    CONSTRAINT chk_casino_session_payout_attempts CHECK (payout_attempts >= 0)
);

CREATE INDEX idx_casino_session_student ON casino_sessions (organization_id, course_id, student_id, status);
CREATE INDEX idx_casino_session_room ON casino_sessions (organization_id, room_id, status);
CREATE INDEX idx_casino_session_hold ON casino_sessions (hold_id) WHERE hold_id IS NOT NULL;
CREATE INDEX idx_casino_session_payout ON casino_sessions (payout_event_id) WHERE payout_event_id IS NOT NULL;
CREATE INDEX idx_casino_session_status ON casino_sessions (status);

CREATE TABLE casino_rounds (
    id              BIGSERIAL PRIMARY KEY,
    organization_id UUID                           NOT NULL,
    course_id       VARCHAR(100)                   NOT NULL,
    room_id         BIGINT                         NOT NULL,
    game            VARCHAR(30)                    NOT NULL,
    -- Drawn result (number, cards) as JSON text.
    outcome         TEXT                           NOT NULL,
    -- Effect on the course bank: positive when the bank won.
    bank_delta      BIGINT                         NOT NULL,
    created_at      TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT uk_casino_round_id_organization UNIQUE (id, organization_id),
    CONSTRAINT fk_casino_round_room FOREIGN KEY (room_id, organization_id)
        REFERENCES casino_rooms (id, organization_id),
    CONSTRAINT chk_casino_round_game CHECK (game IN ('ROULETTE', 'BLACKJACK', 'TRUCO'))
);

CREATE INDEX idx_casino_round_room ON casino_rounds (organization_id, course_id, room_id, created_at);

CREATE TABLE casino_round_actions (
    id              BIGSERIAL PRIMARY KEY,
    organization_id UUID                           NOT NULL,
    round_id        BIGINT                         NOT NULL,
    session_id      BIGINT                         NOT NULL,
    student_id      VARCHAR(100)                   NOT NULL,
    -- Order of the action within its round.
    seq             INTEGER                        NOT NULL,
    type            VARCHAR(30)                    NOT NULL,
    detail          TEXT                           NOT NULL,
    chips_before    BIGINT                         NOT NULL,
    chips_after     BIGINT                         NOT NULL,
    created_at      TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT uk_casino_round_action_seq UNIQUE (round_id, seq),
    CONSTRAINT fk_casino_round_action_round FOREIGN KEY (round_id, organization_id)
        REFERENCES casino_rounds (id, organization_id),
    CONSTRAINT fk_casino_round_action_session FOREIGN KEY (session_id, organization_id)
        REFERENCES casino_sessions (id, organization_id),
    CONSTRAINT chk_casino_round_action_seq CHECK (seq >= 0),
    CONSTRAINT chk_casino_round_action_chips CHECK (chips_before >= 0 AND chips_after >= 0)
);

CREATE INDEX idx_casino_round_action_session ON casino_round_actions (organization_id, session_id, round_id);
CREATE INDEX idx_casino_round_action_student ON casino_round_actions (organization_id, student_id, created_at);

-- amount is signed: positive raises the bank, negative lowers it; balance_after is the balance once applied.
CREATE TABLE casino_bank_movements (
    id              BIGSERIAL PRIMARY KEY,
    organization_id UUID                           NOT NULL,
    course_id       VARCHAR(100)                   NOT NULL,
    type            VARCHAR(30)                    NOT NULL,
    amount          BIGINT                         NOT NULL,
    balance_after   BIGINT                         NOT NULL,
    round_id        BIGINT,
    actor_id        VARCHAR(100),
    created_at      TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT fk_casino_bank_movement_round FOREIGN KEY (round_id, organization_id)
        REFERENCES casino_rounds (id, organization_id),
    CONSTRAINT chk_casino_bank_movement_type CHECK (type IN (
        'BUDGET_SET', 'MANUAL_TOPUP', 'PERIOD_REFILL', 'ROUND_RESULT', 'TRUCO_COMMISSION'
    )),
    CONSTRAINT chk_casino_bank_movement_balance CHECK (balance_after >= 0)
);

CREATE INDEX idx_casino_bank_movement_course ON casino_bank_movements (organization_id, course_id, created_at);

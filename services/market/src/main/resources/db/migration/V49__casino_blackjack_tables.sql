-- Casino phase 2 (blackjack): shared tables of a room, their seats, and the table of each round.
-- Additive only: two new tables and one nullable column on casino_rounds.
-- A table keeps a copy of the room config it was created with and the round in play as JSON text.
CREATE TABLE casino_tables (
    id                   BIGSERIAL PRIMARY KEY,
    organization_id      UUID                           NOT NULL,
    course_id            VARCHAR(100)                   NOT NULL,
    room_id              BIGINT                         NOT NULL,
    -- Version of the room when the table was created.
    room_version         BIGINT                         NOT NULL,
    config               TEXT                           NOT NULL,
    turn_timeout_seconds INTEGER                        NOT NULL,
    phase                VARCHAR(30)                    NOT NULL,
    -- End of the betting window or of the current turn; empty while waiting.
    phase_deadline       TIMESTAMP(6) WITHOUT TIME ZONE,
    round_state          TEXT,
    closed               BOOLEAN                        NOT NULL DEFAULT FALSE,
    version              BIGINT                         NOT NULL DEFAULT 0,
    created_at           TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    updated_at           TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT uk_casino_table_id_organization UNIQUE (id, organization_id),
    CONSTRAINT fk_casino_table_room FOREIGN KEY (room_id, organization_id)
        REFERENCES casino_rooms (id, organization_id),
    CONSTRAINT chk_casino_table_phase CHECK (phase IN ('WAITING', 'BETTING', 'PLAYING')),
    CONSTRAINT chk_casino_table_turn_timeout CHECK (turn_timeout_seconds > 0)
);

CREATE INDEX idx_casino_table_room ON casino_tables (organization_id, room_id, closed);
CREATE INDEX idx_casino_table_deadline ON casino_tables (phase_deadline);

CREATE TABLE casino_table_seats (
    id              BIGSERIAL PRIMARY KEY,
    organization_id UUID                           NOT NULL,
    table_id        BIGINT                         NOT NULL,
    seat_no         INTEGER                        NOT NULL,
    session_id      BIGINT                         NOT NULL,
    student_id      VARCHAR(100)                   NOT NULL,
    -- The student left with a hand in play; the seat is freed when the round ends.
    leaving         BOOLEAN                        NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    CONSTRAINT uk_casino_table_seat_no UNIQUE (table_id, seat_no),
    CONSTRAINT uk_casino_table_seat_session UNIQUE (session_id),
    CONSTRAINT fk_casino_table_seat_table FOREIGN KEY (table_id, organization_id)
        REFERENCES casino_tables (id, organization_id),
    CONSTRAINT fk_casino_table_seat_session FOREIGN KEY (session_id, organization_id)
        REFERENCES casino_sessions (id, organization_id),
    CONSTRAINT chk_casino_table_seat_no CHECK (seat_no BETWEEN 1 AND 5)
);

-- Empty for roulette spins.
ALTER TABLE casino_rounds ADD COLUMN table_id BIGINT;
ALTER TABLE casino_rounds ADD CONSTRAINT fk_casino_round_table FOREIGN KEY (table_id, organization_id)
    REFERENCES casino_tables (id, organization_id);
CREATE INDEX idx_casino_round_table ON casino_rounds (table_id) WHERE table_id IS NOT NULL;

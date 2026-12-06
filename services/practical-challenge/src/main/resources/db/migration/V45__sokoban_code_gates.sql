-- Isolated Sokoban "code gates" subsystem: no existing table is altered.
-- Challenge ids are varchar(36), like practical_challenges.practical_challenge_id.
CREATE TABLE sokoban_levels (
    id uuid NOT NULL,
    challenge_id varchar(36) NOT NULL,
    grid_width smallint NOT NULL,
    grid_height smallint NOT NULL,
    walls jsonb NOT NULL,
    player_start_row smallint NOT NULL,
    player_start_col smallint NOT NULL,
    box_start_row smallint NOT NULL,
    box_start_col smallint NOT NULL,
    goal_row smallint NOT NULL,
    goal_col smallint NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_sokoban_levels PRIMARY KEY (id),
    CONSTRAINT uq_sokoban_levels_challenge UNIQUE (challenge_id),
    CONSTRAINT fk_sokoban_levels_challenge FOREIGN KEY (challenge_id)
        REFERENCES practical_challenges (practical_challenge_id)
);

CREATE TABLE sokoban_gates (
    id uuid NOT NULL,
    level_id uuid NOT NULL,
    row_index smallint NOT NULL,
    col_index smallint NOT NULL,
    topic varchar(120) NOT NULL,
    description text NOT NULL,
    checks jsonb NOT NULL,
    CONSTRAINT pk_sokoban_gates PRIMARY KEY (id),
    CONSTRAINT uq_sokoban_gates_cell UNIQUE (level_id, row_index, col_index),
    CONSTRAINT fk_sokoban_gates_level FOREIGN KEY (level_id)
        REFERENCES sokoban_levels (id) ON DELETE CASCADE
);

CREATE TABLE sokoban_attempt_state (
    id uuid NOT NULL,
    challenge_id varchar(36) NOT NULL,
    student_id varchar(255) NOT NULL,
    player_row smallint NOT NULL,
    player_col smallint NOT NULL,
    player_dir varchar(10) NOT NULL DEFAULT 'down',
    box_row smallint NOT NULL,
    box_col smallint NOT NULL,
    unlocked_gate_ids jsonb NOT NULL DEFAULT '[]',
    gate_attempt_counts jsonb NOT NULL DEFAULT '{}',
    solved boolean NOT NULL DEFAULT false,
    started_at timestamp(6) with time zone NOT NULL,
    completed_at timestamp(6) with time zone,
    CONSTRAINT pk_sokoban_attempt_state PRIMARY KEY (id),
    CONSTRAINT uq_sokoban_attempt_student UNIQUE (challenge_id, student_id),
    CONSTRAINT fk_sokoban_attempt_challenge FOREIGN KEY (challenge_id)
        REFERENCES practical_challenges (practical_challenge_id)
);

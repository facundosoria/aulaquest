CREATE TABLE course_parameter_snapshot_state (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    valid_snapshot BOOLEAN NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

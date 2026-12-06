-- G09-HU01: challenge, course assignment, and challenge version.
-- Every domain table uses a UUID primary key, audit fields, and logical deletion
-- (created_by, created_at, updated_at, deleted_at). No migration defines physical
-- cascade deletion. Domain deletion is always logical.

CREATE TABLE challenge (
    id               UUID PRIMARY KEY,
    author_id        UUID         NOT NULL,
    type             VARCHAR(30)  NOT NULL,
    status           VARCHAR(30)  NOT NULL,
    current_version  INTEGER,
    created_by       UUID         NOT NULL,
    created_at       TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at       TIMESTAMP,
    archived_at      TIMESTAMP
);

CREATE INDEX idx_challenge_created_by ON challenge (created_by);

CREATE TABLE challenge_course_assignment (
    id           UUID PRIMARY KEY,
    challenge_id UUID         NOT NULL REFERENCES challenge (id),
    course_id    UUID         NOT NULL,
    created_by   UUID         NOT NULL,
    created_at   TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at   TIMESTAMP,
    deleted_at   TIMESTAMP
);

CREATE INDEX idx_challenge_course_assignment_course_id ON challenge_course_assignment (course_id);
CREATE INDEX idx_challenge_course_assignment_challenge_id ON challenge_course_assignment (challenge_id);

CREATE TABLE challenge_version (
    id                UUID PRIMARY KEY,
    challenge_id      UUID          NOT NULL REFERENCES challenge (id),
    version_number    INTEGER       NOT NULL,
    title             VARCHAR(255)  NOT NULL,
    description       TEXT,
    difficulty        VARCHAR(30)   NOT NULL,
    content_reference VARCHAR(255),
    created_by        UUID          NOT NULL,
    created_at        TIMESTAMP     NOT NULL DEFAULT now(),
    deleted_at        TIMESTAMP,
    CONSTRAINT uq_challenge_version_number UNIQUE (challenge_id, version_number)
);

CREATE INDEX idx_challenge_version_challenge_id ON challenge_version (challenge_id);
CREATE INDEX idx_challenge_version_created_by ON challenge_version (created_by);

-- Immutable readable names for challenge templates and student attempts.
-- Legacy rows keep null: names are only assigned while a repository does not
-- exist yet and are never re-derived after materialization.

ALTER TABLE practical_challenges
    ADD COLUMN repository_slug varchar(75);

ALTER TABLE attempts
    ADD COLUMN repository_name varchar(100);

ALTER TABLE attempts
    ADD COLUMN attempt_ordinal integer;

CREATE UNIQUE INDEX uq_attempts_attempt_ordinal
    ON attempts (practical_challenge_id, student_id, attempt_ordinal);

CREATE TABLE repository_name_reservations (
    canonical_repository_name varchar(100) NOT NULL,
    repository_name varchar(100) NOT NULL,
    reservation_kind varchar(16) NOT NULL,
    owner_id varchar(64) NOT NULL,
    practical_challenge_id varchar(36),
    student_id varchar(255),
    academic_ordinal integer,
    name_title_seed text,
    professor_username_seed varchar(39),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_repository_name_reservations PRIMARY KEY (canonical_repository_name),
    CONSTRAINT ck_repository_name_reservation_canonical
        CHECK (canonical_repository_name = lower(repository_name)),
    CONSTRAINT ck_repository_name_reservation_kind
        CHECK (reservation_kind IN ('TEMPLATE', 'ATTEMPT')),
    CONSTRAINT ck_repository_name_reservation_template
        CHECK (reservation_kind <> 'TEMPLATE'
            OR (practical_challenge_id IS NOT NULL
                AND name_title_seed IS NOT NULL
                AND professor_username_seed IS NOT NULL)),
    CONSTRAINT ck_repository_name_reservation_attempt
        CHECK (reservation_kind <> 'ATTEMPT'
            OR (practical_challenge_id IS NOT NULL
                AND student_id IS NOT NULL
                AND academic_ordinal BETWEEN 1 AND 999))
);

CREATE UNIQUE INDEX uq_repository_reservation_owner
    ON repository_name_reservations (reservation_kind, owner_id);

CREATE UNIQUE INDEX uq_repository_reservation_ordinal
    ON repository_name_reservations (reservation_kind, practical_challenge_id, student_id, academic_ordinal);

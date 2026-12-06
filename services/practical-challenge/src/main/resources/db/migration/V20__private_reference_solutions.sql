-- Private authoring snapshots; never part of tutor evidence or student templates.
CREATE TABLE reference_solution_revisions (
    revision_id uuid NOT NULL PRIMARY KEY,
    challenge_id varchar(36) NOT NULL REFERENCES practical_challenges(practical_challenge_id),
    revision_number integer NOT NULL CHECK (revision_number > 0),
    content text NOT NULL,
    content_hash varchar(64) NOT NULL,
    template_commit_sha varchar(40) NOT NULL,
    statement_hash varchar(64) NOT NULL,
    created_by varchar(255) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT uq_reference_solution_revision UNIQUE (challenge_id, revision_number)
);

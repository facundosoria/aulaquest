-- V46 inline practical challenges (bug hunting and code completion, MVP).
-- An inline attempt has no student repository: its answer, revision and quality live in the attempt
-- row, and it pins an immutable grading version (source plus answer key) when it starts.
-- Additive: workspace attempts keep their repository and leave every new column null.

ALTER TABLE attempts ALTER COLUMN repository_url DROP NOT NULL;

CREATE TABLE inline_grading_versions (
    inline_grading_version_id uuid NOT NULL,
    practical_challenge_id varchar(36) NOT NULL,
    template_commit_sha varchar(40) NOT NULL,
    source text NOT NULL,
    answer_key text NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_inline_grading_versions PRIMARY KEY (inline_grading_version_id),
    CONSTRAINT fk_inline_grading_versions_challenge FOREIGN KEY (practical_challenge_id)
        REFERENCES practical_challenges (practical_challenge_id),
    CONSTRAINT uq_inline_grading_version UNIQUE (practical_challenge_id, template_commit_sha)
);

ALTER TABLE attempts ADD COLUMN inline_grading_version_id uuid;
ALTER TABLE attempts ADD COLUMN answer_json text;
ALTER TABLE attempts ADD COLUMN answer_revision integer;
ALTER TABLE attempts ADD COLUMN answer_saved_at timestamp(6) with time zone;
ALTER TABLE attempts ADD COLUMN inline_quality numeric(5, 2);
ALTER TABLE attempts ADD CONSTRAINT fk_attempt_inline_grading_version
    FOREIGN KEY (inline_grading_version_id) REFERENCES inline_grading_versions (inline_grading_version_id);

CREATE TABLE inline_item_verdicts (
    inline_item_verdict_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    item_id varchar(64) NOT NULL,
    correct boolean NOT NULL,
    source varchar(64) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_inline_item_verdicts PRIMARY KEY (inline_item_verdict_id),
    CONSTRAINT fk_inline_item_verdicts_attempt FOREIGN KEY (attempt_id) REFERENCES attempts (attempt_id),
    CONSTRAINT uq_inline_item_verdict UNIQUE (attempt_id, item_id)
);

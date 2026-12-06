-- Stored reports of the static validation of a template version, one per exact pair of commits and per version of
-- the rule set. The table owns no organization_id: it is a child through its challenge, which has organization_id
-- NOT NULL since V109, so it inherits the organization of that challenge and is only reached through it.
-- Additive: nothing reads it unless the validation runs (app.template-validation.mode is shadow or on).
-- tests_sha is the empty string, never NULL, when the tests branch does not exist, so the unique key also holds then.

CREATE TABLE challenge_template_validations (
    id uuid NOT NULL,
    challenge_id varchar(36) NOT NULL,
    version_id uuid,
    main_sha varchar(40) NOT NULL,
    tests_sha varchar(40) NOT NULL,
    validator_version varchar(16) NOT NULL,
    status varchar(24) NOT NULL,
    report text NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_challenge_template_validations PRIMARY KEY (id),
    CONSTRAINT fk_challenge_template_validation_challenge FOREIGN KEY (challenge_id)
        REFERENCES practical_challenges (practical_challenge_id),
    CONSTRAINT uq_challenge_template_validation UNIQUE (challenge_id, main_sha, tests_sha, validator_version),
    CONSTRAINT ck_challenge_template_validation_status
        CHECK (status IN ('VALID', 'VALID_WITH_WARNINGS', 'INVALID', 'UNSUPPORTED', 'ERROR'))
);

CREATE INDEX idx_challenge_template_validation_latest ON challenge_template_validations (challenge_id, created_at DESC);

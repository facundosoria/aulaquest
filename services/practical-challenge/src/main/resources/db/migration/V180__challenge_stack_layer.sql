-- Toolchain layers of each practical challenge for the microVM guest (Mac). A challenge needs a build when
-- its template commit (practical_challenges.version_commit_sha) differs from built_commit_sha: a new
-- commit, from provisioning or from a template sync, makes it buildable again without any trigger.
CREATE TABLE challenge_stack_layer (
    practical_challenge_id VARCHAR(36)  NOT NULL,
    -- Commit the current or last build worked on.
    commit_sha             VARCHAR(64)  NOT NULL,
    -- Commit whose layers are published; null until the first build succeeds.
    built_commit_sha       VARCHAR(64),
    -- BUILDING, READY or FAILED.
    state                  VARCHAR(16)  NOT NULL,
    claim_token            VARCHAR(64),
    lease_until            TIMESTAMP WITH TIME ZONE,
    -- Failed builds of commit_sha; a new commit starts again from zero.
    attempts               INTEGER      NOT NULL DEFAULT 0,
    error                  VARCHAR(500),
    updated_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    row_version            BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT pk_challenge_stack_layer PRIMARY KEY (practical_challenge_id),
    CONSTRAINT fk_challenge_stack_layer_challenge FOREIGN KEY (practical_challenge_id)
        REFERENCES practical_challenges (practical_challenge_id) ON DELETE CASCADE
);

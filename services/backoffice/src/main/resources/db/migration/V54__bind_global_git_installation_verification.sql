-- V54__bind_global_git_installation_verification.sql
-- The global GitHub App installation is verified against Practical Challenges (issue #199).
-- New flows no longer trust a manually requested organization: the canonical
-- organization comes from the verified response. The id is bound to the state
-- before the remote call so a concurrent callback cannot replace it.

ALTER TABLE administration.git_installation_flow
    ALTER COLUMN requested_organization DROP NOT NULL;

ALTER TABLE administration.git_installation_flow
    ADD COLUMN IF NOT EXISTS verification_installation_id BIGINT;

ALTER TABLE administration.git_installation_flow
    ADD CONSTRAINT ck_git_installation_flow_verification_id
    CHECK (verification_installation_id IS NULL OR verification_installation_id > 0);

COMMENT ON COLUMN administration.git_installation_flow.requested_organization
    IS 'Organization requested manually by legacy flows; null for verified flows';

COMMENT ON COLUMN administration.git_installation_flow.verification_installation_id
    IS 'Installation id bound to the state before the remote verification';

-- P2.5: fingerprints of the code the AI returned to a student (AI_RESPONSE.codeFragments and AI_TOOL_CALL.fingerprints),
-- so a paste or an insertion can be compared by hash without re-reading the events. The rows are derived from the
-- evidence store and can be rebuilt; they never hold the text of a fragment. The organization is copied from the
-- persisted attempt, never defaulted.
CREATE TABLE ai_code_fragments (
    fragment_id            uuid         PRIMARY KEY,
    attempt_id             varchar(36)  NOT NULL REFERENCES attempts (attempt_id),
    organization_id        uuid         NOT NULL,
    session_id             uuid         NOT NULL,
    source_event_id        uuid         NOT NULL,
    source_type            varchar(32)  NOT NULL,
    fingerprint            varchar(80)  NOT NULL,
    normalized_fingerprint varchar(80),
    line_count             integer      NOT NULL,
    observed_at            timestamptz  NOT NULL,
    created_at             timestamptz  NOT NULL,
    CONSTRAINT ck_ai_code_fragments_source CHECK (source_type IN ('AI_RESPONSE', 'AI_TOOL_CALL')),
    CONSTRAINT ck_ai_code_fragments_lines CHECK (line_count >= 0),
    CONSTRAINT uq_ai_code_fragments_source UNIQUE (source_event_id, fingerprint)
);
CREATE INDEX idx_ai_code_fragments_attempt ON ai_code_fragments (attempt_id, observed_at);
CREATE INDEX idx_ai_code_fragments_org_fingerprint ON ai_code_fragments (organization_id, fingerprint);

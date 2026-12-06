-- Automatic Desktop submission at the academic deadline. A paired desktop that can seal its workspace at the
-- deadline says so at the exchange (supports_deadline_upload); the flag belongs to that session only, so a new
-- pairing decides again. Existing sessions never opted in.
ALTER TABLE assessment_sessions ADD COLUMN supports_deadline_upload boolean NOT NULL DEFAULT false;

-- One immutable claim per attempt: the single commit the desktop sealed at the deadline, the session that sealed
-- it and the end of the upload window. A replay of the same request finds this row; a second commit or another
-- session is refused. The claim grants nothing by itself: the Git write and the freeze check it later.
-- fallback_sha is the delivery head read before the claim was stored (null when the branch held nothing beyond
-- its starter commit): what the deadline freeze delivers when the sealed commit never arrives. confirmed_at is set
-- once, when the Git relay proved the sealed commit was accepted inside the window.
CREATE TABLE deadline_upload_claims (
    attempt_id varchar(36) NOT NULL,
    session_id uuid NOT NULL,
    commit_sha varchar(64) NOT NULL,
    upload_id uuid NOT NULL,
    claimed_at timestamp(6) with time zone NOT NULL,
    upload_until timestamp(6) with time zone NOT NULL,
    fallback_sha varchar(64),
    confirmed_at timestamp(6) with time zone,
    CONSTRAINT pk_deadline_upload_claims PRIMARY KEY (attempt_id),
    CONSTRAINT uq_deadline_upload_claims_upload UNIQUE (upload_id),
    CONSTRAINT fk_deadline_upload_claims_attempt FOREIGN KEY (attempt_id) REFERENCES attempts (attempt_id),
    CONSTRAINT fk_deadline_upload_claims_session FOREIGN KEY (session_id)
        REFERENCES assessment_sessions (session_id),
    CONSTRAINT ck_deadline_upload_claims_sha CHECK (commit_sha ~ '^([0-9a-f]{40}|[0-9a-f]{64})$')
);

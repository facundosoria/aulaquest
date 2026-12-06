-- Indexes for the checks that look across the attempts of one challenge (SHARED_EXTERNAL_PASTE and
-- SHARED_DEVICE). assessment_events keeps no organization: it is inherited through session and attempt, so
-- every query filters attempts.organization_id inside the SQL. payload is jsonb, so the paste text hash is
-- indexed as an expression, and only for the paste events.
CREATE INDEX idx_assessment_events_paste_hash
    ON assessment_events ((payload ->> 'textHash'))
    WHERE event_type = 'EDITOR_PASTE';

CREATE INDEX idx_session_device_key ON assessment_sessions (device_key_id);

CREATE INDEX idx_attempts_challenge_cohort
    ON attempts (organization_id, practical_challenge_id, course_cohort_id);

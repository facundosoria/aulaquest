-- SHARED_PROMPT compares the normalized text of the questions two students asked the AI. The expression is the one
-- CrossStudentReadRepository.SHARED_PROMPTS uses, so the join does not scan every request of the platform.
CREATE INDEX idx_assessment_events_ai_request_prompt
    ON assessment_events (md5(lower(regexp_replace(trim(payload ->> 'message'), '\s+', ' ', 'g'))))
    WHERE event_type = 'AI_REQUEST' AND stream = 'SERVER';

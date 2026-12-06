-- V4: agent notes on forum threads (D19). V1 to V3 are frozen.
-- A note is created PENDING when a post, answer or comment mentions @agente, and llm-service
-- completes it through AGENT_MENTION_RESOLVED. It lives apart from post_answers so it never
-- takes part in accepting, voting, answer ordering, answers_count or the unanswered tab.

CREATE TABLE post_agent_notes (
    id UUID PRIMARY KEY,                               -- request_id of COMMUNITY_AGENT_MENTIONED
    cohort_id UUID NOT NULL REFERENCES cohort_communities(cohort_id) ON DELETE CASCADE,
    post_id UUID NOT NULL,
    answer_id UUID NULL,                               -- set when an answer or a comment on it mentioned
    comment_id UUID NULL REFERENCES post_comments(id) ON DELETE CASCADE,
    trigger_type VARCHAR(20) NOT NULL,                 -- 'POST', 'ANSWER', 'COMMENT'
    trigger_id UUID NOT NULL,                          -- post, answer or comment that mentioned
    requested_by_user_id UUID NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    reply_markdown TEXT NULL,
    citations JSONB NULL,
    is_hidden BOOLEAN NOT NULL DEFAULT false,
    is_deleted BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT fk_agent_notes_post_cohort FOREIGN KEY (post_id, cohort_id)
        REFERENCES posts (id, cohort_id) ON DELETE CASCADE,
    -- MATCH SIMPLE skips the check while answer_id IS NULL.
    CONSTRAINT fk_agent_notes_answer_post FOREIGN KEY (answer_id, post_id)
        REFERENCES post_answers (id, post_id) ON DELETE CASCADE,
    CONSTRAINT ck_agent_notes_trigger_type CHECK (trigger_type IN ('POST', 'ANSWER', 'COMMENT')),
    CONSTRAINT ck_agent_notes_status
        CHECK (status IN ('PENDING', 'READY', 'BLOCKED', 'DISCARDED', 'LIMITED', 'FAILED'))
);

CREATE INDEX idx_agent_notes_post ON post_agent_notes(post_id, created_at);
-- Rate limit lookups: notes a user requested on a thread in the last hour.
CREATE INDEX idx_agent_notes_requester ON post_agent_notes(post_id, requested_by_user_id, created_at);
-- At most one pending note per mentioning message.
CREATE UNIQUE INDEX uq_agent_notes_one_pending ON post_agent_notes(trigger_id) WHERE status = 'PENDING';

ALTER TABLE content_reports DROP CONSTRAINT ck_reports_target_type;
ALTER TABLE content_reports
    ADD CONSTRAINT ck_reports_target_type CHECK (target_type IN ('POST', 'ANSWER', 'COMMENT', 'AGENT_NOTE'));

ALTER TABLE moderation_audit_logs DROP CONSTRAINT ck_moderation_logs_target_type;
ALTER TABLE moderation_audit_logs
    ADD CONSTRAINT ck_moderation_logs_target_type
        CHECK (target_type IN ('POST', 'ANSWER', 'COMMENT', 'AGENT_NOTE'));

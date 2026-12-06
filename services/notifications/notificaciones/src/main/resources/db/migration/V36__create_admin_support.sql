-- Migration: V36__create_admin_support.sql
-- Description: Admin support chat: the reason of contact and the audit trail (HU3/5, T02 and T06).
--
-- A SUPPORT channel is the one an ADMIN opens; the reason is the motive of contact the story fixes at
-- 100 characters, and it is only meaningful there, not on a course-bound room. The audit table is
-- append-only: every support opening and every ADMIN message leaves a row, which is what gives the
-- administrative messaging its traceability.

ALTER TABLE chat_channel ADD COLUMN reason VARCHAR(100);

-- The reason belongs only to a support channel.
ALTER TABLE chat_channel ADD CONSTRAINT ck_chat_channel_reason_support
    CHECK (reason IS NULL OR type = 'SUPPORT');

CREATE TABLE chat_admin_audit (
    id UUID PRIMARY KEY,
    admin_user_id UUID NOT NULL,
    recipient_user_id UUID NOT NULL,
    channel_id UUID NOT NULL,
    reason VARCHAR(100),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    ip VARCHAR(64)
);

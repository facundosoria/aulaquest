-- Migration: V85__add_no_self_block_constraint.sql
-- Prevents a user from blocking themselves (HU-13 T01).
ALTER TABLE chat_user_block
    ADD CONSTRAINT chk_no_self_block CHECK (blocker_id <> blocked_id);

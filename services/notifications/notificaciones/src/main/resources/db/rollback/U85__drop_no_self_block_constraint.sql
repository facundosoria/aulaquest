-- Rollback for V85__add_no_self_block_constraint.sql
ALTER TABLE chat_user_block
    DROP CONSTRAINT IF EXISTS chk_no_self_block;

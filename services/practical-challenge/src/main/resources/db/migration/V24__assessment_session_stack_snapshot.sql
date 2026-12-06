-- V24 session stack snapshot: the CON-400 stack the challenge ran with, resolved at pairing and
-- stored so read-time signals (TML-016 IMAGE_DIGEST_MISMATCH) can compare reported toolchain
-- digests without calling T02 again. Nullable on purpose: sessions opened before this migration
-- carry no snapshot and therefore raise no image flag (honest-empty, never a guess).
ALTER TABLE assessment_sessions ADD COLUMN stack_snapshot text;

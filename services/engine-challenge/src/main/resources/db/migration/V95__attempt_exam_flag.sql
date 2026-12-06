-- Exam attempts opened with attempt_type = EXAM. The flag counts the attempt as a normal
-- attempt (it keeps its attempt_number) but tells the opening that no life is at stake.
-- Additive and defaulted. Attempts opened before this migration keep the exam flag Roadmap
-- already reported for them, so an exam already in progress does not stake a life after the
-- deploy.
ALTER TABLE attempt ADD COLUMN is_exam BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE attempt SET is_exam = TRUE WHERE node_is_exam IS TRUE;

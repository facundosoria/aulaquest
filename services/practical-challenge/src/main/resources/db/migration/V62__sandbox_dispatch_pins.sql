-- V62 sandbox_dispatch_pins: the content of the first dispatch of an attempt to the Sandbox.
--
-- The Sandbox keys a run on the Idempotency-Key (the attempt id) AND the hash of the content it was
-- sent: profile, student, course, attempt, repository and commit of the code, and repository, commit
-- and path of the tests. The same key with the same content answers with the same run (whatever its
-- state, even a failed one); the same key with different content is a 409 SANDBOX_IDEMPOTENCY_CONFLICT.
-- Every later dispatch of the attempt (retries of the sweeper, the deadline recovery) is therefore sent
-- with exactly these values, written before the first POST, and not with whatever the attempt or the
-- challenge hold by then (for example a test commit that moved).
--
-- Attempts whose first dispatch happened before this migration have no row: the first dispatch after
-- it pins the values current at that moment.

CREATE TABLE sandbox_dispatch_pins (
    attempt_id  varchar(36)  PRIMARY KEY,
    profile_id  varchar(255) NOT NULL,
    student_id  varchar(255),
    course_id   varchar(255),
    source_repo varchar(255) NOT NULL,
    source_sha  varchar(64)  NOT NULL,
    tests_repo  varchar(255) NOT NULL,
    tests_sha   varchar(64)  NOT NULL,
    tests_path  varchar(512) NOT NULL,
    pinned_at   timestamp(6) with time zone NOT NULL
);

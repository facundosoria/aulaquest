-- V25 attempt deadline: Motor (T03) owns the attempt lifecycle and decides its
-- deadline. It may send it when it opens the attempt (optional "deadline" of
-- POST /attempts); this column records it as sent, so the assessment session
-- caps its token and closes the attempt against the real deadline instead of
-- the mocked one (M2). Nullable: an attempt opened without it carries none, and
-- outside the dev profile pairing such an attempt answers 503 until Motor sends
-- it. This script only runs in the prod profile (Flyway enabled), while
-- dev/tests keep Hibernate ddl-auto against H2.

ALTER TABLE attempts ADD COLUMN deadline timestamp(6) with time zone;

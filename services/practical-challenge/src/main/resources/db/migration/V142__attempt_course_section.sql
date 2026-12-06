-- Additive and nullable: the course section (unit or sub-unit) the attempt was opened from, as sent by Motor.
-- It belongs to the attempt, not to the challenge, because one challenge can be placed in several courses or
-- sections. It is forwarded to the tutor to scope its material; attempts that predate the column, or that were
-- opened without a section, keep NULL and the tutor keeps searching the whole course.
ALTER TABLE attempts
    ADD COLUMN IF NOT EXISTS course_section_id varchar(36);

-- Additive and nullable: SHA-256 of the normalized material selection of a tutor question, so a retry with the
-- same Idempotency-Key but another selection is rejected like a changed question. The selection itself is not
-- stored; NULL means the question had no selection (and every interaction that predates the column).
ALTER TABLE tutor_interactions
    ADD COLUMN IF NOT EXISTS document_selection_hash varchar(64);

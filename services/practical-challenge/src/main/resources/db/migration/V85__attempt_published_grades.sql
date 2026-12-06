-- V85 first graded correction of each attempt that was announced to the Motor as CHALLENGE_CORRECTED.
--
-- The Motor closes an attempt with the first CHALLENGE_CORRECTED that carries a grade (COMPLETED with its
-- quality, or NO_COMPILE as 0.00) and ignores the ones without a grade (ERROR). That grade is the base the
-- Motor checks the previous_quality of revision 2 against (Motor contract v0.3, section 4.3), so a grade
-- adjustment reads it from here instead of the newest final correction. The row is written once, by the
-- announcement itself, and never changes: a later correction of the same attempt does not replace it.
--
-- correction_id is null when the announced grade has no correction row (LLM grading, inline attempts).

CREATE TABLE attempt_published_grades (
    attempt_id    varchar(36) PRIMARY KEY,
    status        varchar(16) NOT NULL CHECK (status IN ('COMPLETED', 'NO_COMPILE')),
    quality       numeric(5,2) NOT NULL CHECK (quality BETWEEN 0 AND 100),
    correction_id uuid,
    published_at  timestamptz NOT NULL
);

-- Attempts announced before this table existed: their first graded correction, oldest first. Corrections
-- that only store evidence for the LLM evaluator were never announced. This is a best-effort reconstruction:
-- creation order stands for announcement order, published_at is the correction's creation time and not the
-- announcement time, and an attempt whose announced grade has no correction row (LLM grading, inline attempts)
-- gets no row, so its first grade adjustment answers 409.
-- Historical engine totals can be outside [0, 100] because of old rounding. Keep those original
-- corrections untouched and omit their base until it is reconciled with the Motor announcement.
-- Range filtering must happen AFTER choosing the first grade: a newer valid correction cannot
-- replace the grade originally announced. NO_COMPILE always has the effective grade 0.00.
DO $$
DECLARE
    omitted_count bigint;
BEGIN
    WITH first_graded AS (
        SELECT DISTINCT ON (attempt_id) attempt_id, status,
               CASE WHEN status = 'NO_COMPILE' THEN 0.00 ELSE quality END AS quality,
               engine_correction_id, creation_datetime
        FROM engine_corrections
        WHERE evidence_only = false
          AND (status = 'NO_COMPILE' OR (status = 'COMPLETED' AND quality IS NOT NULL))
        ORDER BY attempt_id, creation_datetime, engine_correction_id
    ), backfilled AS (
        INSERT INTO attempt_published_grades (attempt_id, status, quality, correction_id, published_at)
        SELECT attempt_id, status, quality, engine_correction_id, creation_datetime
        FROM first_graded
        WHERE quality BETWEEN 0 AND 100
        RETURNING attempt_id
    )
    SELECT (SELECT count(*) FROM first_graded) - (SELECT count(*) FROM backfilled)
    INTO omitted_count;

    IF omitted_count > 0 THEN
        RAISE WARNING 'V85: omitted % out-of-range historical grade base(s); original corrections are unchanged and require reconciliation',
            omitted_count;
    END IF;
END
$$;

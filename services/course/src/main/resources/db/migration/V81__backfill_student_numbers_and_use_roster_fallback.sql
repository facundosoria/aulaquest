-- Preserve roster numbers on existing enrollment rows when the number is missing.
UPDATE enrollment e
SET student_number = sr.student_number
FROM student_roster sr
WHERE e.course_cohort_id = sr.course_cohort_id
  AND e.student_id = sr.student_id
  AND e.student_number IS NULL
  AND sr.student_number IS NOT NULL
  AND sr.is_active = TRUE;
-- Adds the student number and a normalized search text to the participants view.
-- search_text is lower case without accents: name, last name, email and
-- student number, so the API can match each search word independently.
CREATE OR REPLACE VIEW view_cohort_participants AS
SELECT
    e.id AS id,
    e.course_cohort_id AS course_cohort_id,
    e.student_id AS user_id,
    sr.first_name AS first_name,
    sr.last_name AS last_name,
    COALESCE(e.institutional_email, sr.institutional_email) AS email,
    CAST('STUDENT' AS VARCHAR(50)) AS role,
    CASE WHEN e.is_active = FALSE THEN 'WITHDRAWN' ELSE CAST(e.status AS VARCHAR(50)) END AS status,
    CAST(NULL AS UUID) AS group_id,
    CAST(NULL AS VARCHAR(100)) AS group_name,
    CAST(NULL AS TIMESTAMP) AS last_connection_datetime,
    e.enrolled_datetime AS enrolled_datetime,
    COALESCE(e.student_number, sr.student_number) AS student_number,
    CAST(TRANSLATE(LOWER(CONCAT_WS(' ', sr.first_name, sr.last_name, COALESCE(e.institutional_email, sr.institutional_email), COALESCE(e.student_number, sr.student_number))),
        'áàâäãåéèêëíìîïóòôöõúùûüñç', 'aaaaaaeeeeiiiiooooouuuunc') AS VARCHAR(1024)) AS search_text
FROM enrollment e
LEFT JOIN student_roster sr
    ON sr.id = (
        SELECT sr2.id FROM student_roster sr2
        WHERE sr2.course_cohort_id = e.course_cohort_id
          AND sr2.is_active = TRUE
          AND (
              (sr2.student_id IS NOT NULL AND sr2.student_id = e.student_id)
              OR (sr2.student_number IS NOT NULL AND sr2.student_number = e.student_number)
          )
        ORDER BY CASE WHEN sr2.student_id = e.student_id THEN 0 ELSE 1 END, sr2.id ASC
        LIMIT 1
    )
WHERE (e.is_active = TRUE OR EXISTS (SELECT 1 FROM enrollment_withdrawal ew WHERE ew.enrollment_id = e.id))

UNION ALL

SELECT
    ccp.id AS id,
    ccp.course_cohort_id AS course_cohort_id,
    ccp.professor_id AS user_id,
    CAST(NULL AS VARCHAR(255)) AS first_name,
    CAST(NULL AS VARCHAR(255)) AS last_name,
    ccp.institutional_email AS email,
    CAST(ccp.role AS VARCHAR(50)) AS role,
    CASE WHEN ccp.is_active = FALSE THEN 'WITHDRAWN' ELSE 'ACTIVE' END AS status,
    CAST(NULL AS UUID) AS group_id,
    CAST(NULL AS VARCHAR(100)) AS group_name,
    CAST(NULL AS TIMESTAMP) AS last_connection_datetime,
    ccp.created_datetime AS enrolled_datetime,
    CAST(NULL AS VARCHAR(30)) AS student_number,
    CAST(TRANSLATE(LOWER(ccp.institutional_email),
        'áàâäãåéèêëíìîïóòôöõúùûüñç', 'aaaaaaeeeeiiiiooooouuuunc') AS VARCHAR(1024)) AS search_text
FROM course_cohort_professor ccp
WHERE (
    ccp.is_active = TRUE
    OR (
        ccp.id = (
            SELECT ccp_last.id FROM course_cohort_professor ccp_last
            WHERE ccp_last.course_cohort_id = ccp.course_cohort_id
              AND ccp_last.professor_id = ccp.professor_id
            ORDER BY ccp_last.created_datetime DESC, ccp_last.id DESC
            LIMIT 1
        )
        AND NOT EXISTS (
            SELECT 1 FROM course_cohort_professor ccp_active
            WHERE ccp_active.course_cohort_id = ccp.course_cohort_id
              AND ccp_active.professor_id = ccp.professor_id
              AND ccp_active.is_active = TRUE
        )
        AND NOT EXISTS (
            SELECT 1 FROM enrollment e_active
            WHERE e_active.course_cohort_id = ccp.course_cohort_id
              AND e_active.student_id = ccp.professor_id
              AND e_active.is_active = TRUE
        )
    )
)

UNION ALL

SELECT
    sr_pend.id AS id,
    sr_pend.course_cohort_id AS course_cohort_id,
    sr_pend.student_id AS user_id,
    sr_pend.first_name AS first_name,
    sr_pend.last_name AS last_name,
    sr_pend.institutional_email AS email,
    CAST('STUDENT' AS VARCHAR(50)) AS role,
    CAST('PENDING' AS VARCHAR(50)) AS status,
    CAST(NULL AS UUID) AS group_id,
    CAST(NULL AS VARCHAR(100)) AS group_name,
    CAST(NULL AS TIMESTAMP) AS last_connection_datetime,
    sr_pend.created_datetime AS enrolled_datetime,
    sr_pend.student_number AS student_number,
    CAST(TRANSLATE(LOWER(CONCAT_WS(' ', sr_pend.first_name, sr_pend.last_name, sr_pend.institutional_email, sr_pend.student_number)),
        'áàâäãåéèêëíìîïóòôöõúùûüñç', 'aaaaaaeeeeiiiiooooouuuunc') AS VARCHAR(1024)) AS search_text
FROM student_roster sr_pend
WHERE sr_pend.is_active = TRUE
  AND sr_pend.student_id IS NULL
  AND NOT EXISTS (
      SELECT 1 FROM enrollment e_match
      WHERE e_match.course_cohort_id = sr_pend.course_cohort_id
        AND (e_match.is_active = TRUE OR EXISTS (SELECT 1 FROM enrollment_withdrawal ew WHERE ew.enrollment_id = e_match.id))
        AND e_match.student_number IS NOT NULL
        AND e_match.student_number = sr_pend.student_number
  );


-- Tema 05 owns Git commit references; practicalness comes from the challenge type.
UPDATE challenge_version AS version_row
SET content_reference = CASE
    WHEN EXISTS (
        SELECT 1
        FROM practical_content_receipt AS receipt
        WHERE receipt.challenge_id = challenge_row.id
    ) THEN challenge_row.id::text
    ELSE NULL
END
FROM challenge AS challenge_row
WHERE version_row.challenge_id = challenge_row.id
  AND challenge_row.type = 'PRACTICAL';

ALTER TABLE attempt DROP COLUMN practical_content_id;
ALTER TABLE practical_content_receipt DROP COLUMN content_id;

-- One PENDING report per reporter and target (issue #264).
-- Version note: develop has up to V16 (#261 V15, #262 V16), #258 is V17 and #259 is V18, so this migration is V19 and must be
-- merged after both. The read-then-insert duplicate check in ReportService let two simultaneous
-- requests create two PENDING reports; this index is the guarantee, the check only gives the clearer error.

-- Existing duplicates would make the index fail to build: keep the oldest PENDING report of each
-- reporter and target (ties broken by id) and dismiss the others, as a moderator would.
UPDATE content_reports r
SET status = 'DISMISSED',
    reviewed_at = now(),
    resolution_notes = 'Dismissed automatically: duplicate pending report from the same reporter on the same content'
FROM (
    SELECT id,
           ROW_NUMBER() OVER (PARTITION BY reporter_user_id, target_type, target_id
                              ORDER BY created_at, id) AS position
    FROM content_reports
    WHERE status = 'PENDING'
) ranked
WHERE r.id = ranked.id
  AND ranked.position > 1;

CREATE UNIQUE INDEX uq_content_reports_one_pending
    ON content_reports (reporter_user_id, target_type, target_id)
    WHERE status = 'PENDING';

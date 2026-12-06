-- Task #9331: publication duration, pause balance, cohort cutoff snapshot and final expiry.
-- Additive only: new nullable columns, existing values are never rewritten.
ALTER TABLE course_catalog_offers
    ADD COLUMN publication_duration_minutes  INTEGER,
    ADD COLUMN publication_remaining_seconds BIGINT,
    ADD COLUMN publication_activated_at      TIMESTAMP(6) WITHOUT TIME ZONE,
    ADD COLUMN publication_cohort_cutoff_at  TIMESTAMP(6) WITHOUT TIME ZONE,
    ADD COLUMN publication_expired_at        TIMESTAMP(6) WITHOUT TIME ZONE;

ALTER TABLE course_catalog_offers
    ADD CONSTRAINT chk_offer_publication_duration_positive
        CHECK (publication_duration_minutes IS NULL OR publication_duration_minutes >= 1),
    ADD CONSTRAINT chk_offer_publication_remaining_non_negative
        CHECK (publication_remaining_seconds IS NULL OR publication_remaining_seconds >= 0);

-- Legacy rows (plan 9331, pendiente 3). LOCALTIMESTAMP is the migration instant in the session
-- time zone; Flyway runs inside the application, and pgjdbc opens the session with the JVM default
-- time zone, which is the zone of the application Clock that wrote publication_expires_at.
-- A past date is expired for good: the marker keeps the original expiry instant.
UPDATE course_catalog_offers
SET publication_expired_at = publication_expires_at
WHERE publication_expires_at IS NOT NULL
  AND publication_expires_at <= LOCALTIMESTAMP;

-- An inactive row with a future date freezes the balance left at migration time; it runs only
-- after activation. Active rows keep their date as a fixed deadline (no column to fill).
UPDATE course_catalog_offers
SET publication_remaining_seconds = FLOOR(EXTRACT(EPOCH FROM (publication_expires_at - LOCALTIMESTAMP)))
WHERE active = FALSE
  AND publication_expires_at IS NOT NULL
  AND publication_expires_at > LOCALTIMESTAMP;

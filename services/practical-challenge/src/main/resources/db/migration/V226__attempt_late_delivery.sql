-- Motor sends the time-limit policy of the pinned challenge version at activation. With MARK_LATE a desktop
-- attempt stays open past its academic deadline until the late window Motor allows (its abandonment cutoff),
-- so this service must not freeze it at the deadline. on_time_limit and late_until keep what Motor sent;
-- late_close_at is the instant this service closes the attempt (late_until minus a safety margin), null when
-- the attempt closes at its academic deadline. The columns are nullable: an attempt without them behaves as
-- before. attempts already carries organization_id.
ALTER TABLE attempts ADD COLUMN on_time_limit varchar(16);
ALTER TABLE attempts ADD COLUMN late_until timestamp(6) with time zone;
ALTER TABLE attempts ADD COLUMN late_close_at timestamp(6) with time zone;
-- A deadline freeze records the close instant as its submission, which can be hours in the past after an outage:
-- frozen_recorded_at keeps the wall-clock instant the freeze was made, so the dispatch retry window and the pending
-- metric are measured from it. Null for freezes made before this migration and for submits (same instant).
ALTER TABLE attempts ADD COLUMN frozen_recorded_at timestamp(6) with time zone;
ALTER TABLE attempts ADD CONSTRAINT ck_attempts_on_time_limit
    CHECK (on_time_limit IS NULL OR on_time_limit IN ('CLOSE', 'SUBMIT', 'MARK_LATE'));

ALTER TABLE bug_fix_baselines
    ADD COLUMN dispatch_started_at timestamp(6) with time zone,
    ADD COLUMN recovery_requested_at timestamp(6) with time zone;

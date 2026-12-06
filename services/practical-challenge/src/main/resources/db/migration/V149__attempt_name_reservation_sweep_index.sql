-- The orphan-reservation sweeper reads the ATTEMPT reservations of a bounded age
-- window on every pass. Without an index that pass scans the whole reservation
-- history, one attempts probe per row; this index turns it into a range scan of
-- the window: (reservation_kind, created_at).
--
-- Additive and forward-only: no row is rewritten and no reservation is released
-- by the migration itself.

CREATE INDEX ix_repository_name_reservations_kind_created_at
    ON repository_name_reservations (reservation_kind, created_at);

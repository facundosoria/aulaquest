-- US-8394 T02 (Task-8409): a draft keeps its requested duration before the
-- opening window (starts_at, ends_at) exists. Additive and nullable, so
-- existing rows stay valid; mode keeps its NOT NULL constraint.
ALTER TABLE auctions ADD COLUMN duration_minutes INTEGER;

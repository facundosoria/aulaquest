-- Monotonic reservation round of one asynchronous practical attempt. Accounting fences a late
-- reserve or release with this generation; it advances only after a confirmed release and a
-- genuinely fresh activation decision.
ALTER TABLE attempt ADD COLUMN reservation_generation INTEGER NULL;

-- Durable release decision of the round being released. The key and generation are reused on
-- every retry until Accounting acknowledges, so a lost answer cannot open a second round.
ALTER TABLE attempt ADD COLUMN release_key UUID NULL;

ALTER TABLE attempt ADD COLUMN release_requested_at TIMESTAMP NULL;

ALTER TABLE attempt ADD COLUMN release_confirmed_at TIMESTAMP NULL;

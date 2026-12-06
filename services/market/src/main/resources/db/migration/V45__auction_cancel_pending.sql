-- GitHub #357 / Task #14266: a cohort archived while the winner charge of an auction is in flight marks the auction
-- cancel_pending, so a failed charge cancels it instead of failing the settlement. False by default (today's
-- behaviour) and only set by the archive, so existing rows need no backfill.
ALTER TABLE auctions ADD COLUMN cancel_pending BOOLEAN NOT NULL DEFAULT FALSE;

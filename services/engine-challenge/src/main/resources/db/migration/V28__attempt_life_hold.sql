-- Stores the Accounting life-hold identifier for the attempt reservation.
-- Null when no life was at stake (lifeAtStake = false) or when the attempt
-- is a RECOVERY category (which never reserves a life).
ALTER TABLE attempt ADD COLUMN life_hold_id VARCHAR(36);

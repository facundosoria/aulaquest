-- US-7697 T05: run before deploying the revoke_failed flag.
-- Existing rows get false; no purchase state or stock is changed.
BEGIN;
ALTER TABLE orders ADD COLUMN IF NOT EXISTS revoke_failed BOOLEAN NOT NULL DEFAULT FALSE;
COMMIT;

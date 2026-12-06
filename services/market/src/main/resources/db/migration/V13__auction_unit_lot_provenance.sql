-- Keep the entity's nullable provenance as the sole source-offer identity.
-- Abort before any destructive change when two recorded non-null origins disagree.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM auctions
        WHERE source_offer_id IS NOT NULL
          AND item_source_offer_id IS NOT NULL
          AND source_offer_id <> item_source_offer_id
    ) THEN
        RAISE EXCEPTION 'Auction source-offer provenance columns diverge';
    END IF;
END $$;

UPDATE auctions
SET source_offer_id = item_source_offer_id
WHERE source_offer_id IS NULL AND item_source_offer_id IS NOT NULL;

ALTER TABLE auctions ALTER COLUMN source_offer_id DROP NOT NULL;
ALTER TABLE auctions DROP COLUMN item_source_offer_id;

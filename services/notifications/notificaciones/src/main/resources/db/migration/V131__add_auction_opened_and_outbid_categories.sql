-- Maps AUCTION_OPENED and AUCTION_OUTBID to the MARKET category
-- so user notification preferences (SUBASTAS) and category filters
-- correctly categorize them.

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'AUCTION_OPENED', 'MARKET', 'system', TIMESTAMPTZ '2026-11-02T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'AUCTION_OPENED');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'AUCTION_OUTBID', 'MARKET', 'system', TIMESTAMPTZ '2026-11-02T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'AUCTION_OUTBID');

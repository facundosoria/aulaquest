-- Maps COLLECTIVE_GOAL_* types to the MARKET category
-- so user notification preferences (SUBASTAS) and category filters
-- correctly categorize them.

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'COLLECTIVE_GOAL_PUBLISHED', 'MARKET', 'system', TIMESTAMPTZ '2026-11-02T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'COLLECTIVE_GOAL_PUBLISHED');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'COLLECTIVE_GOAL_CLOSING_SOON', 'MARKET', 'system', TIMESTAMPTZ '2026-11-02T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'COLLECTIVE_GOAL_CLOSING_SOON');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'COLLECTIVE_GOAL_FUNDED', 'MARKET', 'system', TIMESTAMPTZ '2026-11-02T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'COLLECTIVE_GOAL_FUNDED');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'COLLECTIVE_GOAL_FAILED', 'MARKET', 'system', TIMESTAMPTZ '2026-11-02T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'COLLECTIVE_GOAL_FAILED');

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
SELECT 'COLLECTIVE_GOAL_CANCELLED', 'MARKET', 'system', TIMESTAMPTZ '2026-11-02T00:00:00Z', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_type_category WHERE notification_type = 'COLLECTIVE_GOAL_CANCELLED');

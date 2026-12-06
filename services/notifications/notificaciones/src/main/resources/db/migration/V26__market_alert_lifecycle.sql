ALTER TABLE user_notifications
    ADD COLUMN trade_item_id VARCHAR(100),
    ADD COLUMN auction_ends_at TIMESTAMPTZ,
    ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE;

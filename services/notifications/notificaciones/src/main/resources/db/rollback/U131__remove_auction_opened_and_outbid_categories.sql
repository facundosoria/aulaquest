-- Rollback for V131__add_auction_opened_and_outbid_categories.sql

DELETE FROM notification_type_category
WHERE notification_type IN ('AUCTION_OPENED', 'AUCTION_OUTBID');

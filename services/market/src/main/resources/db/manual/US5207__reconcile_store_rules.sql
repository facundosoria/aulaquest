-- US-5207: run offline, after backup, inside one database transaction.
-- FIRST run US5207__preflight_store_rules.sql separately; proceed only with ZERO rows.
-- GREATEST below is defensive clamping, NOT validation of historical capacity.
-- Retain offer/order identities and the legacy column; never delete history.
-- Legacy deleted flags are permanent; this maintenance never restores an offer.

-- Hidden historical orders still represent physical sales.
UPDATE course_catalog_offers
SET units_sold = (
    SELECT COUNT(*) FROM orders
    WHERE orders.offer_id = course_catalog_offers.id AND orders.status = 'CONFIRMED'
);

-- Finite in-flight reservations are retained until settled or compensated.
-- Delivered-but-unsettled cancellations quarantine their unit for manual review.
UPDATE course_catalog_offers
SET available_stock = CASE
    WHEN total_stock IS NULL THEN NULL
    ELSE GREATEST(0, total_stock - units_sold - (
        SELECT COUNT(*) FROM orders
        WHERE orders.offer_id = course_catalog_offers.id
          AND (
              (orders.stock_reservation_id IS NOT NULL AND orders.status IN ('CREATED', 'HOLD_REQUESTED', 'HOLD_GRANTED',
                                'ITEM_PROVISION_REQUESTED', 'ITEM_PROVISIONED'))
              OR (orders.status = 'CANCELLED' AND orders.cancellation_reason = 'HOLD_NOT_SETTLED')
          )
    ))
END;

-- Run this read-only query FIRST, with all Market writers stopped after backup.
-- STOP if any rows are returned: repair capacity and rerun before the update script.
-- Counts are calculated from orders, not the stale counters being reconciled.
WITH proposed_counts AS (
    SELECT offer.id AS offer_id, offer.course_id, offer.total_stock,
           COALESCE(SUM(CASE WHEN orders.status = 'CONFIRMED' THEN 1 ELSE 0 END), 0) AS confirmed_count,
           COALESCE(SUM(CASE WHEN (
               (orders.stock_reservation_id IS NOT NULL AND orders.status IN ('CREATED', 'HOLD_REQUESTED', 'HOLD_GRANTED',
                                 'ITEM_PROVISION_REQUESTED', 'ITEM_PROVISIONED'))
               OR (orders.status = 'CANCELLED' AND orders.cancellation_reason = 'HOLD_NOT_SETTLED')
           ) THEN 1 ELSE 0 END), 0) AS reserved_count
    FROM course_catalog_offers offer
    LEFT JOIN orders ON orders.offer_id = offer.id
    GROUP BY offer.id, offer.course_id, offer.total_stock
)
SELECT offer_id, course_id, total_stock, confirmed_count, reserved_count,
       confirmed_count + reserved_count - total_stock AS capacity_deficit
FROM proposed_counts
WHERE total_stock IS NOT NULL AND confirmed_count + reserved_count > total_stock
ORDER BY offer_id;

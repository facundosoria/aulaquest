-- Issue #450: run before deploying #455. Read only, changes nothing.
-- Lists the auctions that can still be edited (DRAFT, SCHEDULED) and carry a
-- source_offer_id although their lot may have been resolved from a template:
-- V12 had source_offer_id NOT NULL, and until #455 a root source_offer_id was
-- stored even when the lot named a template.
-- After #455 a name or description edit of such an auction keeps its stored
-- mechanics; only picking another source re-resolves the lot. Review the rows
-- where the offer is missing, belongs to another organization or course, or
-- whose type, template or mechanics differ from the stored lot, and decide per
-- row (for example clearing source_offer_id).
SELECT a.id,
       a.course_id,
       a.status,
       a.source_offer_id,
       a.item_template_id,
       a.item_type,
       a.item_name,
       a.item_charges,
       a.item_multiplier,
       a.item_boost_mode,
       a.item_duration_minutes,
       a.item_attempts,
       o.course_id   AS offer_course_id,
       o.template_id AS offer_template_id,
       o.item_type   AS offer_item_type,
       o.custom_name AS offer_name,
       o.charges     AS offer_charges,
       o.multiplier  AS offer_multiplier,
       o.boost_mode  AS offer_boost_mode,
       o.duration_minutes AS offer_duration_minutes,
       o.attempts    AS offer_attempts,
       CASE
           WHEN o.id IS NULL THEN 'offer missing'
           WHEN o.organization_id <> a.organization_id THEN 'offer of another organization'
           WHEN o.course_id <> a.course_id THEN 'offer of another course'
           WHEN o.item_type <> a.item_type
               OR o.template_id IS DISTINCT FROM a.item_template_id
               OR o.charges IS DISTINCT FROM a.item_charges
               OR o.multiplier IS DISTINCT FROM a.item_multiplier
               OR o.boost_mode IS DISTINCT FROM a.item_boost_mode
               OR o.duration_minutes IS DISTINCT FROM a.item_duration_minutes
               OR o.attempts IS DISTINCT FROM a.item_attempts THEN 'lot does not match the offer'
           ELSE 'lot matches the offer'
       END AS verdict
FROM auctions a
LEFT JOIN course_catalog_offers o ON o.id = a.source_offer_id
WHERE a.status IN ('DRAFT', 'SCHEDULED')
  AND a.source_offer_id IS NOT NULL
ORDER BY verdict, a.course_id, a.id;

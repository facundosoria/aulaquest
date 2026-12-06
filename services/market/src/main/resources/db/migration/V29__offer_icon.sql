-- Task #13384 (DEC-046): icon shape and colour chosen by the professor, stored with the offer.
-- Additive: the defaults cover new rows; the range per item type is checked by the application.
ALTER TABLE course_catalog_offers
    ADD COLUMN icon_shape   INTEGER     DEFAULT 1         NOT NULL,
    ADD COLUMN icon_variant VARCHAR(16) DEFAULT 'default' NOT NULL;

ALTER TABLE course_catalog_offers
    ADD CONSTRAINT chk_offer_icon_shape_range CHECK (icon_shape BETWEEN 1 AND 4);

-- Existing offers keep the shape the frontend derives today, so none changes its look on deploy.
UPDATE course_catalog_offers
SET icon_shape = CASE item_type
    WHEN 'SHIELD' THEN GREATEST(1, LEAST(4, COALESCE(charges, 1)))
    WHEN 'LIFE' THEN GREATEST(1, LEAST(3, COALESCE(lives_granted, 1)))
    ELSE CASE
        WHEN multiplier IS NULL OR multiplier <= 1.25 THEN 1
        WHEN multiplier <= 1.75 THEN 2
        ELSE 3
    END
END;

-- Icon shape and colour of the chest itself, chosen by the professor, with the fields of the offer icon (DEC-046).
-- Additive: existing chests take shape 1 and 'default', the only drawing they had until now.
-- The upper bound of the check is ItemIcon.CHEST_MAX_SHAPE.
ALTER TABLE chests
    ADD COLUMN icon_shape   INTEGER     DEFAULT 1         NOT NULL,
    ADD COLUMN icon_variant VARCHAR(16) DEFAULT 'default' NOT NULL;

ALTER TABLE chests
    ADD CONSTRAINT chk_chest_icon_shape_range CHECK (icon_shape BETWEEN 1 AND 6);

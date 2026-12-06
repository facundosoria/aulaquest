-- The node and the unit an awarded badge was earned in, as they were named when it was awarded.
-- An earned badge keeps saying which node it was won with even when that node is later deleted.
ALTER TABLE badge_award ADD COLUMN node_name VARCHAR(255);
ALTER TABLE badge_award ADD COLUMN unit_name VARCHAR(255);

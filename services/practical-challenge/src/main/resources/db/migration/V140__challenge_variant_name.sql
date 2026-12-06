-- The teacher may name a pool variant when adding it, so it is told apart at a glance. The name is
-- optional: the base and every variant created before this migration keep NULL, and the front then
-- labels a variant by its number in creation order.
ALTER TABLE practical_challenges ADD COLUMN variant_name varchar(60);

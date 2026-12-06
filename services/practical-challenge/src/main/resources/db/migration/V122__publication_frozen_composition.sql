-- Persist the exact composition document a publication froze, so downstream services read the frozen plan instead
-- of Git or the attempt copy. Additive and nullable: a publication stored before this column has no frozen text,
-- and every consumer refuses to serve it a composition instead of reconstructing one.
ALTER TABLE practical_publications ADD COLUMN composition_json text;

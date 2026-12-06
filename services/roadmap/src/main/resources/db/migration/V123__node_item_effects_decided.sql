-- Marks the nodes whose item effects the teacher set under the replacement contract (items_allowed=true makes the
-- Motor replace the version's list). A non-empty list saved before that only narrowed the policy, so existing rows
-- stay false and keep intersecting instead of widening the item policy on deploy. Additive: nothing existing changes.
ALTER TABLE node ADD COLUMN item_effects_decided boolean NOT NULL DEFAULT FALSE;

-- #302/#403: node-level AI and item overrides reported by the Roadmap gate when an attempt
-- opens, frozen on the attempt so a later node reconfiguration never rewrites a running one.
-- NULL means "no override": the pinned challenge version stays in charge.
-- node_ai_roles uses an empty string for an explicit "no node role".
ALTER TABLE attempt
    ADD COLUMN node_uses_ai BOOLEAN NULL;

ALTER TABLE attempt
    ADD COLUMN node_ai_roles VARCHAR(100) NULL;

ALTER TABLE attempt
    ADD COLUMN node_items_allowed BOOLEAN NULL;

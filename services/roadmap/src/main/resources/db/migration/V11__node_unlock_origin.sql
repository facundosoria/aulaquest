-- T-03.3: a node_unlock row must say WHY it exists, not only that it does.
-- origin distinguishes the two sources: RULE_CHANGE is the freeze made before
-- the professor edits the rules (HU-13 CA4), PROGRESS is the unlock the student
-- reached by passing a prerequisite. Only PROGRESS rows have a cause, so both
-- cause columns stay nullable. Existing rows are all freezes, hence the default,
-- dropped right after so every new row states its origin explicitly.
-- One statement per column: H2 (tests) does not take several in one ALTER.
ALTER TABLE node_unlock ADD COLUMN origin VARCHAR(20) NOT NULL DEFAULT 'RULE_CHANGE';
ALTER TABLE node_unlock ALTER COLUMN origin DROP DEFAULT;
ALTER TABLE node_unlock ADD COLUMN unlocked_by_node_id UUID REFERENCES node (id);
ALTER TABLE node_unlock ADD COLUMN unlocked_by_event_id UUID;

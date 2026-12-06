-- #424: progress unlocks and recovery-policy validation look up reverse edges.
-- Keep deleted edges indexed too: section reconciliation restores them by either endpoint.
CREATE INDEX idx_node_prerequisite_prerequisite ON node_prerequisite (prerequisite_node_id);

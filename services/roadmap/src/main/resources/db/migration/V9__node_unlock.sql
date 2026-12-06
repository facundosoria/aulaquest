-- HU-13 CA4 / RF-CFG-06: changing the unlock rules of a node does not revert the
-- unlocks already reached. Before each rule change the students who already
-- reach the node are recorded here, and from then on they keep it unlocked.
-- Append-only; the unique constraint keeps repeated changes from duplicating rows.
CREATE TABLE node_unlock (
    id          UUID PRIMARY KEY,
    student_id  UUID NOT NULL,
    node_id     UUID NOT NULL REFERENCES node (id),
    unlocked_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_node_unlock UNIQUE (student_id, node_id)
);

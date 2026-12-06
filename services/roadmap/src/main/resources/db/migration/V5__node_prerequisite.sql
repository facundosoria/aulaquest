-- HU-02 (pending): minimal prerequisite edge between two nodes of the same
-- roadmap. Only what HU-15's gate needs to evaluate prerequisito_pendiente;
-- the professor-facing editor for these edges belongs to HU-02.
CREATE TABLE node_prerequisite (
    id                   UUID PRIMARY KEY,
    node_id              UUID NOT NULL REFERENCES node (id),
    prerequisite_node_id UUID NOT NULL REFERENCES node (id),
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at           TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_node_prerequisite UNIQUE (node_id, prerequisite_node_id)
);

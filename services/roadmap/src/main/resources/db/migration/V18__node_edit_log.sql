-- HU-41, CA6 (T-41.4): log de edición de nodos con autor, fecha y campos cambiados.
-- Append-only: las filas nunca se actualizan ni se borran físico (RF-NFR-01).
CREATE TABLE node_edit_log (
    id             UUID PRIMARY KEY,
    node_id        UUID NOT NULL REFERENCES node (id),
    edited_by      UUID,
    changed_fields TEXT NOT NULL,
    edited_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted_at     TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_node_edit_log_node ON node_edit_log (node_id);

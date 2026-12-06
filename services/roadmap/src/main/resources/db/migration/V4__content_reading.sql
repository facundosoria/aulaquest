-- HU-06: content reading. Append-only; the unique constraint guarantees
-- idempotency (CA2): marking the same node twice does not duplicate the row.
CREATE TABLE content_reading (
    id         UUID PRIMARY KEY,
    student_id UUID NOT NULL,
    node_id    UUID NOT NULL REFERENCES node (id),
    read_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_content_reading UNIQUE (student_id, node_id)
);

-- Organizations Users reported as suspended (A4 N-6). It outlives a restart of this service, which
-- the in-memory set of the stream registry did not: after a restart SSE streams were reopened for an
-- organization that Users still had suspended.

CREATE TABLE suspended_organization (
    organization_id UUID PRIMARY KEY,
    suspended_at TIMESTAMP WITH TIME ZONE NOT NULL,
    source_event_id UUID
);

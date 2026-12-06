-- Record the first complete template commit received from Tema 05.
-- It does not make the challenge publishable until revision synchronization is agreed.
CREATE TABLE practical_content_receipt (
    challenge_id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    content_id VARCHAR(255) NOT NULL,
    received_at TIMESTAMP NOT NULL
);

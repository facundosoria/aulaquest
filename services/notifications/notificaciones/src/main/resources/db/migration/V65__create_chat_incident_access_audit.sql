-- Migration: V65__create_chat_incident_access_audit.sql
-- Description: Creates audit table to trace access to retained incident content (HU 5/3 - T06, BR-02).

CREATE TABLE IF NOT EXISTS chat_incident_access_audit (
    id UUID PRIMARY KEY,
    incident_id UUID NOT NULL,
    user_id UUID NOT NULL,
    user_roles VARCHAR(255),
    action VARCHAR(50) NOT NULL DEFAULT 'VIEW_RETAINED_CONTENT',
    accessed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_incident_access_audit_incident FOREIGN KEY (incident_id)
        REFERENCES chat_incident(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_incident_access_audit_incident_time
    ON chat_incident_access_audit (incident_id, accessed_at DESC);

CREATE INDEX IF NOT EXISTS idx_incident_access_audit_user
    ON chat_incident_access_audit (user_id);

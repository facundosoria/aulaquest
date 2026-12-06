-- Marks the course imports created by an AI agent (professor MCP). Their plan only has steps
-- Courses resolves itself, so the creation closes them as COMPLETED. Existing rows stay FALSE:
-- their status does not change.
ALTER TABLE cohort_import ADD COLUMN created_by_agent BOOLEAN NOT NULL DEFAULT FALSE;

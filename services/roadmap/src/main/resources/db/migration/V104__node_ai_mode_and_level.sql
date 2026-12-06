-- How the AI helps in a node: ai_mode TUTOR (Socratic) or AGENT, and for AGENT the agent_level
-- ASSISTED (code answers) or AGENTIC (edits files). Both are nullable: a node that turns the AI
-- off (uses_ai = false) or inherits it (uses_ai IS NULL) carries neither.
ALTER TABLE node ADD COLUMN ai_mode VARCHAR(8);
ALTER TABLE node ADD COLUMN agent_level VARCHAR(10);

-- Nodes that already use the AI keep today's behaviour: the Socratic tutor.
UPDATE node SET ai_mode = 'TUTOR' WHERE uses_ai = TRUE;

ALTER TABLE node ADD CONSTRAINT chk_node_ai_mode
    CHECK (ai_mode IS NULL OR ai_mode IN ('TUTOR', 'AGENT'));
ALTER TABLE node ADD CONSTRAINT chk_node_agent_level
    CHECK (agent_level IS NULL OR agent_level IN ('ASSISTED', 'AGENTIC'));
-- Coherence: the AI settings only exist with uses_ai = TRUE (COALESCE: a NULL operand must not make the CHECK pass);
-- AGENT <-> agent_level present.
ALTER TABLE node ADD CONSTRAINT chk_node_ai_settings_coherent CHECK (
    (ai_mode IS NULL AND agent_level IS NULL)
    OR (COALESCE(uses_ai, FALSE) = TRUE AND COALESCE(ai_mode, '') = 'TUTOR' AND agent_level IS NULL)
    OR (COALESCE(uses_ai, FALSE) = TRUE AND COALESCE(ai_mode, '') = 'AGENT' AND agent_level IS NOT NULL));

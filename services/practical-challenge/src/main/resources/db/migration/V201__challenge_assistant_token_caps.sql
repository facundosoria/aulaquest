ALTER TABLE practical_challenges
    ADD COLUMN socratic_tutor_max_tokens INTEGER CHECK (socratic_tutor_max_tokens IS NULL OR socratic_tutor_max_tokens > 0),
    ADD COLUMN assisted_max_tokens INTEGER CHECK (assisted_max_tokens IS NULL OR assisted_max_tokens > 0),
    ADD COLUMN agent_max_tokens INTEGER CHECK (agent_max_tokens IS NULL OR agent_max_tokens > 0),
    ADD COLUMN assistant_token_caps_updated_at TIMESTAMPTZ,
    ADD COLUMN assistant_token_caps_updated_by VARCHAR(255);

-- Marks when an @agente mention stopped waiting: a reply, an llm reason, or the local timeout.
-- The immutability triggers do not block this column because it is not message content.
ALTER TABLE chat_message ADD COLUMN IF NOT EXISTS agent_resolved_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_chat_message_agent_awaited
    ON chat_message (created_at)
    WHERE invocation_id IS NOT NULL AND agent_resolved_at IS NULL AND author_type = 'USER';

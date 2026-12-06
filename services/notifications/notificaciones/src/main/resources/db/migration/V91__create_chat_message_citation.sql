-- Citations returned with an agent answer. They are immutable with the message and
-- disappear together with it. document_id is nullable: a repeated answer of an old
-- mention can arrive without that field, and the reply must still be published.
CREATE TABLE IF NOT EXISTS chat_message_citation (
    message_id UUID NOT NULL REFERENCES chat_message(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    document_id UUID,
    document_name VARCHAR(500) NOT NULL,
    page_number INTEGER,
    chunk_index INTEGER,
    excerpt VARCHAR(300) NOT NULL,
    PRIMARY KEY (message_id, position),
    CONSTRAINT chat_message_citation_position_non_negative CHECK (position >= 0),
    CONSTRAINT chat_message_citation_page_non_negative CHECK (page_number IS NULL OR page_number >= 0),
    CONSTRAINT chat_message_citation_chunk_non_negative CHECK (chunk_index IS NULL OR chunk_index >= 0)
);

CREATE INDEX IF NOT EXISTS idx_chat_message_citation_message
    ON chat_message_citation (message_id, position);

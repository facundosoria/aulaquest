-- Polls attached to one course-group message.
CREATE TABLE chat_poll (
    id UUID NOT NULL,
    message_id UUID NOT NULL,
    channel_id UUID NOT NULL,
    creator_id UUID NOT NULL,
    question TEXT NOT NULL,
    selection_mode VARCHAR(20) NOT NULL,
    max_selections INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    closed_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_chat_poll PRIMARY KEY (id),
    CONSTRAINT uq_chat_poll_message UNIQUE (message_id),
    CONSTRAINT fk_chat_poll_message FOREIGN KEY (message_id) REFERENCES chat_message (id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_poll_channel FOREIGN KEY (channel_id) REFERENCES chat_channel (id) ON DELETE CASCADE,
    CONSTRAINT ck_chat_poll_selection_mode CHECK (selection_mode IN ('SINGLE', 'MULTIPLE')),
    CONSTRAINT ck_chat_poll_status CHECK (status IN ('OPEN', 'CLOSED'))
);

CREATE INDEX idx_chat_poll_channel ON chat_poll (channel_id);

CREATE TABLE chat_poll_option (
    id UUID NOT NULL,
    poll_id UUID NOT NULL,
    position INTEGER NOT NULL,
    label VARCHAR(500) NOT NULL,
    CONSTRAINT pk_chat_poll_option PRIMARY KEY (id),
    CONSTRAINT uq_chat_poll_option_position UNIQUE (poll_id, position),
    CONSTRAINT fk_chat_poll_option_poll FOREIGN KEY (poll_id) REFERENCES chat_poll (id) ON DELETE CASCADE
);

CREATE TABLE chat_poll_vote (
    id UUID NOT NULL,
    poll_id UUID NOT NULL,
    option_id UUID NOT NULL,
    user_id UUID NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_chat_poll_vote PRIMARY KEY (id),
    CONSTRAINT uq_chat_poll_vote UNIQUE (poll_id, user_id, option_id),
    CONSTRAINT fk_chat_poll_vote_poll FOREIGN KEY (poll_id) REFERENCES chat_poll (id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_poll_vote_option FOREIGN KEY (option_id) REFERENCES chat_poll_option (id) ON DELETE CASCADE
);

CREATE INDEX idx_chat_poll_vote_poll_user ON chat_poll_vote (poll_id, user_id);

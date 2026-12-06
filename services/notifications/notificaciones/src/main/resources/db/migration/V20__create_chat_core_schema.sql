-- Migration: V1__create_chat_core_schema.sql
-- Description: Core messaging schema of the chat module (HU3/11, T03 and T04).
--
-- One channel table discriminated by type: there is no separate "rooms" and "conversations".
-- Columns that moderation (G02/4) and retention (G02/5) need are reserved here on purpose, so
-- those epics add behaviour instead of re-migrating the whole schema.
--
-- This is the first migration of the chat module's own Flyway history. The appeal and moderation
-- incident tables that used to be V1 and V2 moved to V2 and V3 behind this one: they ALTER and
-- reference the tables created here, so they cannot run first. Flyway was disabled when they were
-- written, so neither had ever been applied in any environment.

CREATE TABLE chat_channel (
    id UUID PRIMARY KEY,
    type VARCHAR(40) NOT NULL,
    -- The finer kind the conversation policy decided. type is derivable from it but not the other
    -- way round: a support channel does not remember whether it was opened staff-to-staff or by an
    -- admin, and that distinction is part of what the API returns. The CHECK below keeps the two
    -- columns from ever disagreeing.
    room_kind VARCHAR(40) NOT NULL,
    name VARCHAR(120) NOT NULL,
    course_id UUID,
    status VARCHAR(20) NOT NULL,
    is_academic_record BOOLEAN NOT NULL DEFAULT FALSE,
    pair_key VARCHAR(220),
    archive_effect VARCHAR(40) NOT NULL,
    ai_interactions_preserved BOOLEAN NOT NULL DEFAULT FALSE,
    pending_moderation_kept BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    archived_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uk_chat_channel_pair_key UNIQUE (pair_key),
    CONSTRAINT ck_chat_channel_type
        CHECK (type IN ('COURSE_GROUP', 'STUDENT_DIRECT', 'TEACHER_DIRECT', 'SUPPORT')),
    CONSTRAINT ck_chat_channel_room_kind
        CHECK (room_kind IN ('GROUP', 'STUDENT_PAIR', 'STUDENT_TEACHER', 'STAFF', 'ADMIN_DIRECT')),
    CONSTRAINT ck_chat_channel_kind_matches_type
        CHECK ((room_kind = 'GROUP' AND type = 'COURSE_GROUP')
            OR (room_kind = 'STUDENT_PAIR' AND type = 'STUDENT_DIRECT')
            OR (room_kind = 'STUDENT_TEACHER' AND type = 'TEACHER_DIRECT')
            OR (room_kind IN ('STAFF', 'ADMIN_DIRECT') AND type = 'SUPPORT')),
    CONSTRAINT ck_chat_channel_status
        CHECK (status IN ('DRAFT', 'ACTIVE', 'READ_ONLY')),
    CONSTRAINT ck_chat_channel_archive_effect
        CHECK (archive_effect IN ('PURGE_SOCIAL', 'RETAIN_UNDER_REGIME', 'UNTOUCHED')),
    -- A course group channel is meaningless without its course; the other three are not bound to one.
    CONSTRAINT ck_chat_channel_course_binding
        CHECK (type <> 'COURSE_GROUP' OR course_id IS NOT NULL),
    CONSTRAINT ck_chat_channel_archived_at
        CHECK (archived_at IS NULL OR archived_at >= created_at)
);

CREATE INDEX idx_chat_channel_course ON chat_channel (course_id);

CREATE TABLE chat_channel_member (
    id UUID PRIMARY KEY,
    channel_id UUID NOT NULL,
    user_id UUID NOT NULL,
    member_role VARCHAR(20) NOT NULL,
    joined_at TIMESTAMP WITH TIME ZONE NOT NULL,
    left_at TIMESTAMP WITH TIME ZONE,
    -- A membership is meaningless without its channel and holds nothing anybody protects, so it
    -- follows the channel. The messages do NOT: see chat_message below.
    CONSTRAINT fk_chat_channel_member_channel
        FOREIGN KEY (channel_id) REFERENCES chat_channel (id) ON DELETE CASCADE,
    -- Roles as the gateway injects them in X-User-Roles. GESTOR is still decision D1.
    CONSTRAINT ck_chat_channel_member_role
        CHECK (member_role IN ('STUDENT', 'PROFESSOR', 'ADMIN', 'GESTOR')),
    CONSTRAINT ck_chat_channel_member_left_at
        CHECK (left_at IS NULL OR left_at >= joined_at)
);

-- The invariant is "no two ACTIVE rows for the same pair", not "one row ever": somebody who left
-- a channel and comes back gets a second row, and the old one keeps its left_at for the record.
-- A plain UNIQUE cannot say that; a partial unique index can.
CREATE UNIQUE INDEX uk_chat_channel_member_active
    ON chat_channel_member (channel_id, user_id)
    WHERE left_at IS NULL;

CREATE INDEX idx_chat_channel_member_user ON chat_channel_member (user_id);

CREATE TABLE chat_message (
    id UUID PRIMARY KEY,
    channel_id UUID NOT NULL,
    author_id UUID NOT NULL,
    author_type VARCHAR(10) NOT NULL,
    author_role VARCHAR(20) NOT NULL,
    content VARCHAR(2000) NOT NULL,
    parent_message_id UUID,
    reply_type VARCHAR(20) NOT NULL,
    is_thread_root BOOLEAN NOT NULL DEFAULT FALSE,
    thread_reply_count INTEGER NOT NULL DEFAULT 0,
    moderation_status VARCHAR(20) NOT NULL DEFAULT 'NOT_EVALUATED',
    retained BOOLEAN NOT NULL DEFAULT FALSE,
    client_message_id VARCHAR(80),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    -- Neither of these cascades, on purpose. A message can be under appeal or retained by law, and
    -- PurgeProtectionService is what decides whether it may be deleted. ON DELETE CASCADE here
    -- would let deleting a channel, or a parent message, take protected replies with it silently —
    -- the database would be overruling the retention rule instead of enforcing it. The purge walks
    -- the thread itself and refuses to delete a message that still has protected descendants.
    CONSTRAINT fk_chat_message_channel
        FOREIGN KEY (channel_id) REFERENCES chat_channel (id),
    CONSTRAINT fk_chat_message_parent
        FOREIGN KEY (parent_message_id) REFERENCES chat_message (id),
    CONSTRAINT ck_chat_message_content_length
        CHECK (char_length(content) BETWEEN 1 AND 2000),
    CONSTRAINT ck_chat_message_author_type
        CHECK (author_type IN ('USER', 'AGENT')),
    CONSTRAINT ck_chat_message_author_role
        CHECK (author_role IN ('STUDENT', 'PROFESSOR', 'ADMIN', 'GESTOR', 'AGENT')),
    -- The agent is the only author whose role is AGENT, and it is always AGENT when it is the author.
    CONSTRAINT ck_chat_message_agent_role
        CHECK ((author_type = 'AGENT') = (author_role = 'AGENT')),
    CONSTRAINT ck_chat_message_reply_type
        CHECK (reply_type IN ('DIRECT', 'THREAD_REPLY', 'QUOTE')),
    CONSTRAINT ck_chat_message_moderation_status
        CHECK (moderation_status IN ('NOT_EVALUATED', 'PENDING', 'ALLOWED', 'BLOCKED')),
    CONSTRAINT ck_chat_message_thread_reply_count
        CHECK (thread_reply_count >= 0),
    CONSTRAINT ck_chat_message_parent_not_self
        CHECK (parent_message_id IS NULL OR parent_message_id <> id),
    -- A thread reply or a quote without the message it answers is not representable.
    CONSTRAINT ck_chat_message_reply_has_parent
        CHECK (reply_type = 'DIRECT' OR parent_message_id IS NOT NULL)
);

-- Keyset pagination of the history reads this one: 50 rows newest-first for one channel.
CREATE INDEX idx_chat_message_channel_created_at ON chat_message (channel_id, created_at DESC);

CREATE INDEX idx_chat_message_parent ON chat_message (parent_message_id);

-- Client-side idempotency: the same clientMessageId retried by the same author in the same channel
-- must not create a second row. NULL is allowed and does not collide, so a message sent without one
-- is still accepted.
CREATE UNIQUE INDEX uk_chat_message_client_id
    ON chat_message (channel_id, author_id, client_message_id)
    WHERE client_message_id IS NOT NULL;

CREATE TABLE chat_message_receipt (
    message_id UUID NOT NULL,
    user_id UUID NOT NULL,
    delivered_at TIMESTAMP WITH TIME ZONE,
    read_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_chat_message_receipt PRIMARY KEY (message_id, user_id),
    -- A receipt is bookkeeping about a message: once the message is gone it says nothing, and
    -- nobody retains it. It follows the message, so a purge does not have to remember to clean it
    -- up and then fail on a foreign key when it forgets.
    CONSTRAINT fk_chat_message_receipt_message
        FOREIGN KEY (message_id) REFERENCES chat_message (id) ON DELETE CASCADE,
    -- Read implies delivered. A message cannot be read before it arrived.
    CONSTRAINT ck_chat_message_receipt_order
        CHECK (read_at IS NULL OR delivered_at IS NOT NULL),
    CONSTRAINT ck_chat_message_receipt_read_after_delivered
        CHECK (read_at IS NULL OR read_at >= delivered_at)
);

-- Source of truth for the unread counter the Redis layer caches and rebuilds from.
CREATE INDEX idx_chat_message_receipt_unread
    ON chat_message_receipt (user_id)
    WHERE read_at IS NULL;

-- Transactional outbox of the send pipeline: the message and its event are written in one
-- transaction, and a poller publishes to Kafka afterwards.
--
-- The notifications module has an outbox_event table of its own. This one deliberately does NOT
-- copy it: that table has no unique key on event_id (so the same domain event can be stored, and
-- published, twice), no CHECK on status, nothing tying status to published_at, and an index over
-- (status, created_at) that keeps indexing every already-published row the poller will never read
-- again. Those are worth fixing there too, but in that module's own change.
CREATE TABLE chat_outbox_event (
    outbox_id UUID PRIMARY KEY,
    event_id UUID NOT NULL,
    event_type VARCHAR(120) NOT NULL,
    aggregate_type VARCHAR(120) NOT NULL,
    aggregate_id UUID NOT NULL,
    destination_topic VARCHAR(120) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempts INT NOT NULL DEFAULT 0,
    last_error VARCHAR(500),
    next_attempt_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE,
    -- An outbox exists to publish each event exactly once. Without this, a retry that re-inserts
    -- instead of updating publishes the same event twice and the consumers deduplicate or not.
    CONSTRAINT uk_chat_outbox_event_event_id UNIQUE (event_id),
    CONSTRAINT ck_chat_outbox_event_status
        CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    CONSTRAINT ck_chat_outbox_event_attempts CHECK (attempts >= 0),
    -- status and published_at are two spellings of the same fact; keep them from disagreeing.
    CONSTRAINT ck_chat_outbox_event_published
        CHECK ((status = 'PUBLISHED') = (published_at IS NOT NULL))
);

-- The poller asks one question: which events still have to go out, oldest first, that are due now.
-- A partial index answers exactly that and stops growing once a row is published.
CREATE INDEX idx_chat_outbox_event_pending
    ON chat_outbox_event (next_attempt_at, created_at)
    WHERE status <> 'PUBLISHED';

-- A thread must not cross channels: a reply whose parent lives somewhere else would show up in
-- the wrong history and leak content between channels. The rule needs to look at another row, so
-- a CHECK constraint cannot express it.
CREATE FUNCTION chat_guard_message_parent_channel() RETURNS TRIGGER AS $$
BEGIN
    IF NEW.parent_message_id IS NOT NULL
        AND NOT EXISTS (
            SELECT 1 FROM chat_message parent
            WHERE parent.id = NEW.parent_message_id
              AND parent.channel_id = NEW.channel_id
        )
    THEN
        RAISE EXCEPTION 'chat_message parent % is not in channel %',
            NEW.parent_message_id, NEW.channel_id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER chat_message_parent_same_channel
    BEFORE INSERT OR UPDATE ON chat_message
    FOR EACH ROW EXECUTE FUNCTION chat_guard_message_parent_channel();

-- Messages are immutable, but the row is not: moderation advances moderation_status, retention
-- flips retained, and publishing a reply bumps thread_reply_count and is_thread_root. So this is
-- deliberately NOT the append-only trigger that rejects every UPDATE — it freezes the columns that
-- carry what was said and who said it, and leaves the rest writable.
CREATE FUNCTION chat_guard_message_immutable_columns() RETURNS TRIGGER AS $$
BEGIN
    IF NEW.id <> OLD.id
        OR NEW.channel_id <> OLD.channel_id
        OR NEW.author_id <> OLD.author_id
        OR NEW.author_type <> OLD.author_type
        OR NEW.author_role <> OLD.author_role
        OR NEW.content <> OLD.content
        OR NEW.created_at <> OLD.created_at
        OR NEW.parent_message_id IS DISTINCT FROM OLD.parent_message_id
        OR NEW.reply_type <> OLD.reply_type
    THEN
        RAISE EXCEPTION 'chat_message % is immutable: content, author, channel, parent and created_at cannot change',
            OLD.id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER chat_message_immutable_columns
    BEFORE UPDATE ON chat_message
    FOR EACH ROW EXECUTE FUNCTION chat_guard_message_immutable_columns();

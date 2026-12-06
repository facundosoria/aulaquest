-- V1: initial schema of community-service.
-- D10: this is a single V1 migration, recreated until the first shared deployment.
-- After that, only incremental migrations (V2, V3, ...) may be added; never edit V1.
-- Statuses are stored as VARCHAR (no native enum types).
--
-- Moderator assignment validity rule: an assignment in cohort_moderator_assignments
-- is valid iff revoked_at IS NULL AND (expires_at IS NULL OR expires_at > now()).
--
-- Denormalized counters (score, upvotes_count, downvotes_count, answers_count, views_count,
-- usage_count) are maintained by the application in the same transaction as the write that
-- changes them (UPDATE ... SET x = x + :delta). There are no triggers.

CREATE TABLE cohort_communities (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cohort_id UUID NOT NULL UNIQUE,          -- course_cohort_id de tpi-course
    course_base_id UUID NOT NULL,            -- antes "course_id": en tpi-course se llama course_base_id
    name VARCHAR(255) NOT NULL,              -- course_base_name al momento del alta
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE', -- 'ACTIVE' | 'READ_ONLY'
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    archived_at TIMESTAMP WITH TIME ZONE NULL,
    CONSTRAINT ck_cohort_communities_status CHECK (status IN ('ACTIVE', 'READ_ONLY'))
);

CREATE INDEX idx_cohort_communities_cohort_id ON cohort_communities(cohort_id);

CREATE TABLE cohort_moderator_assignments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cohort_id UUID NOT NULL REFERENCES cohort_communities(cohort_id) ON DELETE CASCADE,
    student_user_id UUID NOT NULL,           -- UUID del usuario en tpi-users
    assigned_by_user_id UUID NOT NULL,       -- Docente o Admin que designó
    assigned_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    expires_at TIMESTAMP WITH TIME ZONE NULL, -- NULL indica vigencia indefinida
    revoked_at TIMESTAMP WITH TIME ZONE NULL, -- NULL mientras esté vigente
    revoked_by_user_id UUID NULL,
    reason TEXT NULL,
    revocation_reason TEXT NULL
);

-- Intentionally NOT unique: an expired-but-unrevoked assignment cannot be excluded in an
-- index predicate (now() is not immutable), so "one valid assignment per student and cohort"
-- is enforced by the service, not by the database.
CREATE INDEX idx_active_cohort_moderators
ON cohort_moderator_assignments(cohort_id, student_user_id)
WHERE revoked_at IS NULL;
CREATE TABLE forums (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cohort_id UUID NOT NULL REFERENCES cohort_communities(cohort_id) ON DELETE CASCADE,
    title VARCHAR(150) NOT NULL,
    description TEXT NULL,
    is_official BOOLEAN NOT NULL DEFAULT true,
    display_order INT NOT NULL DEFAULT 0,
    created_by_user_id UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    is_archived BOOLEAN NOT NULL DEFAULT false
);

CREATE INDEX idx_forums_cohort ON forums(cohort_id);

CREATE TABLE tags (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cohort_id UUID NOT NULL REFERENCES cohort_communities(cohort_id) ON DELETE CASCADE,
    name VARCHAR(50) NOT NULL,
    normalized_name VARCHAR(50) NOT NULL,
    usage_count INT NOT NULL DEFAULT 0,
    created_by_user_id UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uq_cohort_tag UNIQUE(cohort_id, normalized_name)
);

CREATE INDEX idx_tags_cohort ON tags(cohort_id, usage_count DESC);
CREATE TABLE posts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cohort_id UUID NOT NULL REFERENCES cohort_communities(cohort_id) ON DELETE CASCADE,
    forum_id UUID NOT NULL REFERENCES forums(id) ON DELETE CASCADE,
    author_user_id UUID NOT NULL,
    post_type VARCHAR(30) NOT NULL DEFAULT 'QUESTION', -- 'QUESTION' o 'CHALLENGE_RESOLUTION'
    challenge_id UUID NULL,                            -- desafío de tpi-engine-challenge
    title VARCHAR(255) NOT NULL,
    content_markdown TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN',        -- 'OPEN', 'CLOSED', 'DUPLICATE', 'HIDDEN', 'LOCKED'
    canonical_post_id UUID NULL REFERENCES posts(id),  -- enlace si es DUPLICATE
    score INT NOT NULL DEFAULT 0,                      -- upvotes - downvotes
    upvotes_count INT NOT NULL DEFAULT 0,
    downvotes_count INT NOT NULL DEFAULT 0,
    answers_count INT NOT NULL DEFAULT 0,
    views_count INT NOT NULL DEFAULT 0,
    is_featured BOOLEAN NOT NULL DEFAULT false,        -- destacada arriba del foro
    is_teacher_validated BOOLEAN NOT NULL DEFAULT false, -- sello docente en resolución
    is_deleted BOOLEAN NOT NULL DEFAULT false,         -- soft delete
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    search_vector tsvector GENERATED ALWAYS AS (
        setweight(to_tsvector('spanish', coalesce(title, '')), 'A') ||
        setweight(to_tsvector('spanish', coalesce(content_markdown, '')), 'B')
    ) STORED,
    -- Target of the composite FK in post_comments: a comment carries its post's cohort.
    CONSTRAINT uq_posts_id_cohort UNIQUE (id, cohort_id),
    CONSTRAINT ck_posts_status CHECK (status IN ('OPEN', 'CLOSED', 'DUPLICATE', 'HIDDEN', 'LOCKED')),
    CONSTRAINT ck_posts_post_type CHECK (post_type IN ('QUESTION', 'CHALLENGE_RESOLUTION'))
);

CREATE INDEX idx_posts_cohort_forum ON posts(cohort_id, forum_id, status);
CREATE INDEX idx_posts_search ON posts USING GIN(search_vector);
CREATE INDEX idx_posts_featured ON posts(cohort_id, is_featured DESC, created_at DESC);
CREATE INDEX idx_posts_canonical ON posts(canonical_post_id) WHERE canonical_post_id IS NOT NULL;

CREATE TABLE post_tags (
    post_id UUID NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
    tag_id UUID NOT NULL REFERENCES tags(id) ON DELETE CASCADE,
    PRIMARY KEY (post_id, tag_id)
);

CREATE TABLE post_answers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    post_id UUID NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
    author_user_id UUID NOT NULL,
    content_markdown TEXT NOT NULL,
    score INT NOT NULL DEFAULT 0,
    upvotes_count INT NOT NULL DEFAULT 0,
    downvotes_count INT NOT NULL DEFAULT 0,
    is_accepted BOOLEAN NOT NULL DEFAULT false,        -- elegida por el autor de la pregunta
    is_teacher_validated BOOLEAN NOT NULL DEFAULT false, -- sello oficial docente
    is_hidden BOOLEAN NOT NULL DEFAULT false,
    is_deleted BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    -- Target of the composite FK in post_comments: a comment on an answer belongs to the answer's post.
    CONSTRAINT uq_answers_id_post UNIQUE (id, post_id)
);

CREATE INDEX idx_answers_post ON post_answers(post_id, is_accepted DESC, is_teacher_validated DESC, score DESC);
-- Una sola respuesta aceptada por pregunta
CREATE UNIQUE INDEX uq_answers_one_accepted ON post_answers(post_id) WHERE is_accepted;

CREATE TABLE post_comments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cohort_id UUID NOT NULL REFERENCES cohort_communities(cohort_id) ON DELETE CASCADE,
    post_id UUID NOT NULL,
    answer_id UUID NULL,                               -- NULL for a comment placed directly on the post
    author_user_id UUID NOT NULL,
    content_text VARCHAR(1000) NOT NULL,
    is_hidden BOOLEAN NOT NULL DEFAULT false,
    is_deleted BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    -- The comment carries the cohort of its post.
    CONSTRAINT fk_comments_post_cohort FOREIGN KEY (post_id, cohort_id)
        REFERENCES posts (id, cohort_id) ON DELETE CASCADE,
    -- The answer must belong to the same post. answer_id is nullable: with the default
    -- MATCH SIMPLE the check is skipped when answer_id IS NULL.
    CONSTRAINT fk_comments_answer_post FOREIGN KEY (answer_id, post_id)
        REFERENCES post_answers (id, post_id) ON DELETE CASCADE
);

CREATE INDEX idx_comments_parent ON post_comments(post_id, answer_id);

CREATE TABLE post_attachments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    post_id UUID NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
    filename VARCHAR(255) NOT NULL,
    file_size BIGINT NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    s3_object_key VARCHAR(500) NOT NULL,               -- clave en Garage
    uploaded_by_user_id UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);
CREATE TABLE post_votes (
    post_id UUID NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
    user_id UUID NOT NULL,
    vote_value SMALLINT NOT NULL CHECK (vote_value IN (1, -1)),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    PRIMARY KEY (post_id, user_id)
);

CREATE TABLE answer_votes (
    answer_id UUID NOT NULL REFERENCES post_answers(id) ON DELETE CASCADE,
    user_id UUID NOT NULL,
    vote_value SMALLINT NOT NULL CHECK (vote_value IN (1, -1)),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    PRIMARY KEY (answer_id, user_id)
);
CREATE TABLE content_reports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cohort_id UUID NOT NULL REFERENCES cohort_communities(cohort_id) ON DELETE CASCADE,
    target_type VARCHAR(20) NOT NULL,                  -- 'POST', 'ANSWER', 'COMMENT'
    target_id UUID NOT NULL,
    reporter_user_id UUID NOT NULL,
    reason VARCHAR(50) NOT NULL,                       -- 'SPAM', 'OFFENSIVE', 'DUPLICATE', 'INAPPROPRIATE', 'OTHER'
    description TEXT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',     -- 'PENDING', 'RESOLVED', 'DISMISSED'
    reviewed_by_user_id UUID NULL,
    reviewed_at TIMESTAMP WITH TIME ZONE NULL,
    resolution_notes TEXT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT ck_reports_status CHECK (status IN ('PENDING', 'RESOLVED', 'DISMISSED')),
    CONSTRAINT ck_reports_target_type CHECK (target_type IN ('POST', 'ANSWER', 'COMMENT')),
    CONSTRAINT ck_reports_reason CHECK (reason IN ('SPAM', 'OFFENSIVE', 'DUPLICATE', 'INAPPROPRIATE', 'OTHER'))
);

CREATE INDEX idx_reports_cohort_status ON content_reports(cohort_id, status);

CREATE TABLE moderation_audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cohort_id UUID NOT NULL REFERENCES cohort_communities(cohort_id) ON DELETE CASCADE,
    moderator_user_id UUID NOT NULL,
    moderator_system_role VARCHAR(20) NOT NULL,        -- 'STUDENT', 'PROFESSOR', 'ADMIN', 'GESTOR' (de tpi-users)
    is_cohort_moderator_delegation BOOLEAN NOT NULL DEFAULT false, -- true si actuó como alumno moderador
    action VARCHAR(50) NOT NULL,                       -- 'HIDE_CONTENT', 'RESTORE_CONTENT', 'CLOSE_POST', 'REOPEN_POST', 'MARK_DUPLICATE', 'EDIT_TAGS', 'LOCK_POST', 'FEATURE_POST'
    target_type VARCHAR(20) NOT NULL,
    target_id UUID NOT NULL,
    reason TEXT NOT NULL,
    details JSONB NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT ck_moderation_logs_target_type CHECK (target_type IN ('POST', 'ANSWER', 'COMMENT'))
);

CREATE INDEX idx_moderation_logs_cohort ON moderation_audit_logs(cohort_id, created_at DESC);
CREATE TABLE challenge_closures (
    user_id UUID NOT NULL,
    challenge_id UUID NOT NULL,
    -- Intentionally NO foreign key to cohort_communities: the cohort community is created
    -- lazily on first access, so a closure event can arrive before the row exists.
    cohort_id UUID NOT NULL,
    closed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    source_event_type VARCHAR(30) NOT NULL,   -- 'CHALLENGE_COMPLETED' | 'ATTEMPT_EXPIRED'
    PRIMARY KEY (user_id, challenge_id, cohort_id),
    CONSTRAINT ck_closures_source_event_type
        CHECK (source_event_type IN ('CHALLENGE_COMPLETED', 'ATTEMPT_EXPIRED'))
);
CREATE TABLE outbox_events (
    id UUID PRIMARY KEY,                    -- = event_id
    topic VARCHAR(100) NOT NULL,
    message_key VARCHAR(100) NOT NULL,
    event_type VARCHAR(60) NOT NULL,
    payload JSONB NOT NULL,                 -- envelope completo
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    published_at TIMESTAMP WITH TIME ZONE NULL
);

-- Poller: oldest unpublished events first.
CREATE INDEX idx_outbox_pending ON outbox_events(created_at) WHERE published_at IS NULL;

CREATE TABLE processed_events (
    event_id UUID PRIMARY KEY,
    topic VARCHAR(100) NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

-- Invitation centre: what each student answered to the invite of a course group.
-- An invitation is the current invite of the course Telegram group or Discord server, offered to the
-- active students of the course who have not answered that same invite. Nothing is copied per student;
-- this table only keeps the answers, so a new link is a new invitation and a paused group stops being
-- offered without touching any row.

CREATE TABLE course_external_invitation_decision (
    id          UUID                     NOT NULL,
    user_id     UUID                     NOT NULL,
    course_id   UUID                     NOT NULL,
    channel     VARCHAR(16)              NOT NULL,
    invite_url  VARCHAR(1024)            NOT NULL,
    decision    VARCHAR(16)              NOT NULL,
    decided_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_course_external_invitation_decision PRIMARY KEY (id),
    CONSTRAINT ck_course_external_invitation_decision_channel CHECK (channel IN ('TELEGRAM', 'DISCORD')),
    CONSTRAINT ck_course_external_invitation_decision_decision CHECK (decision IN ('ACCEPTED', 'DECLINED')),
    CONSTRAINT uq_course_external_invitation_decision
        UNIQUE (user_id, course_id, channel, invite_url)
);

-- The announcement looks up who already answered one invite of one course.
CREATE INDEX idx_course_external_invitation_decision_invite
    ON course_external_invitation_decision (course_id, channel, invite_url);

-- The bell notice of a new invite lives in the Courses category.
INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('EXTERNAL_GROUP_INVITATION', 'COURSES', 'system', TIMESTAMPTZ '2026-10-24T00:00:00Z', 0);

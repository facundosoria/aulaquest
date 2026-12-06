-- Migration: V49__create_wellbeing.sql
-- Description: Student wellbeing ("estado de salud del alumno"): local copy of the signals that feed
-- the 0..100 score, per student and course. Every table is scoped to a (student, course) pair; this
-- service never writes academic data (XP, ranking, grades) and never deletes student rows physically.

-- Editable parameters (section 8 of the design). A single row: the calculation reads it on every run
-- and stamps the version that produced each result.
CREATE TABLE wellbeing_config (
    id SMALLINT PRIMARY KEY,
    weight_progress NUMERIC(4, 3) NOT NULL,
    weight_xp NUMERIC(4, 3) NOT NULL,
    weight_lives_constancy NUMERIC(4, 3) NOT NULL,
    weight_ai NUMERIC(4, 3) NOT NULL,
    base_sad_max INTEGER NOT NULL,
    base_happy_min INTEGER NOT NULL,
    hysteresis_up_to_neutral INTEGER NOT NULL,
    hysteresis_down_to_sad INTEGER NOT NULL,
    hysteresis_up_to_happy INTEGER NOT NULL,
    hysteresis_down_to_neutral INTEGER NOT NULL,
    constancy_weeks INTEGER NOT NULL,
    ai_recent_scores INTEGER NOT NULL,
    specific_message_min_gap INTEGER NOT NULL,
    variants_remembered INTEGER NOT NULL,
    max_notifications_per_week INTEGER NOT NULL,
    recalc_debounce_seconds INTEGER NOT NULL,
    promotion_percentile_min INTEGER,
    zone_id VARCHAR(60) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    updated_by VARCHAR(120) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_wellbeing_config_single_row CHECK (id = 1)
);

INSERT INTO wellbeing_config (id, weight_progress, weight_xp, weight_lives_constancy, weight_ai,
                              base_sad_max, base_happy_min, hysteresis_up_to_neutral,
                              hysteresis_down_to_sad, hysteresis_up_to_happy, hysteresis_down_to_neutral,
                              constancy_weeks, ai_recent_scores, specific_message_min_gap,
                              variants_remembered, max_notifications_per_week, recalc_debounce_seconds,
                              promotion_percentile_min, zone_id, version, updated_by, updated_at)
VALUES (1, 0.300, 0.300, 0.200, 0.200, 39, 70, 42, 37, 72, 65, 4, 5, 10, 2, 1, 5,
        NULL, 'America/Argentina/Buenos_Aires', 0, 'system', TIMESTAMPTZ '2026-10-17T00:00:00Z');

-- Latest known value of every external signal. The per-source timestamps are what make out-of-order
-- events harmless: a late event never overwrites a newer value of the same source.
CREATE TABLE wellbeing_signals (
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    enrolled_at TIMESTAMP WITH TIME ZONE,
    mandatory_completed INTEGER,
    mandatory_available INTEGER,
    optional_available INTEGER,
    xp_recent INTEGER,
    percentile INTEGER,
    xp_median_course INTEGER,
    lives_current INTEGER,
    lives_max INTEGER,
    never_lost_life BOOLEAN,
    progress_updated_at TIMESTAMP WITH TIME ZONE,
    xp_updated_at TIMESTAMP WITH TIME ZONE,
    lives_updated_at TIMESTAMP WITH TIME ZONE,
    membership_updated_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (student_id, course_id),
    CONSTRAINT ck_wellbeing_signals_percentile CHECK (percentile IS NULL OR percentile BETWEEN 0 AND 100),
    CONSTRAINT ck_wellbeing_signals_counts CHECK (
        (mandatory_completed IS NULL OR mandatory_completed >= 0)
        AND (mandatory_available IS NULL OR mandatory_available >= 0)
        AND (lives_current IS NULL OR lives_current >= 0)
        AND (lives_max IS NULL OR lives_max >= 0))
);

CREATE INDEX idx_wellbeing_signals_course ON wellbeing_signals (course_id, active);

-- One row per evaluated practical challenge. Pending scores do not count for the average.
CREATE TABLE wellbeing_ai_scores (
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    challenge_id VARCHAR(120) NOT NULL,
    submission_id VARCHAR(120),
    score INTEGER,
    status VARCHAR(16) NOT NULL,
    issued_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (student_id, course_id, challenge_id),
    CONSTRAINT ck_wellbeing_ai_scores_status CHECK (status IN ('EMITTED', 'PENDING', 'MODIFIED')),
    CONSTRAINT ck_wellbeing_ai_scores_score CHECK (score IS NULL OR score BETWEEN 0 AND 100)
);

CREATE INDEX idx_wellbeing_ai_scores_student_course
    ON wellbeing_ai_scores (student_id, course_id, issued_at DESC);

-- Calendar week (Monday) where the student had at least one attempt or delivery.
CREATE TABLE wellbeing_weekly_activity (
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    week_start DATE NOT NULL,
    active BOOLEAN NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (student_id, course_id, week_start)
);

-- Running result: score, state, components snapshot and chosen message.
CREATE TABLE wellbeing_current (
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    score INTEGER NOT NULL,
    state VARCHAR(10) NOT NULL,
    components TEXT NOT NULL,
    weakest_component VARCHAR(24),
    message_key VARCHAR(60),
    message_text VARCHAR(1000),
    config_version BIGINT NOT NULL,
    template_version INTEGER,
    calculated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (student_id, course_id),
    CONSTRAINT ck_wellbeing_current_state CHECK (state IN ('TRISTE', 'NEUTRO', 'FELIZ')),
    CONSTRAINT ck_wellbeing_current_score CHECK (score BETWEEN 0 AND 100)
);

-- State transitions, whether or not they were announced to the student. notification_event_id is the
-- eventId of the in-process bell notification: retrying the dispatch reuses it and the pipeline
-- deduplicates, so a crash between the change and the bell can never notify twice.
CREATE TABLE wellbeing_state_changes (
    id BIGSERIAL PRIMARY KEY,
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    previous_state VARCHAR(10),
    new_state VARCHAR(10) NOT NULL,
    score INTEGER NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    notification_event_id UUID NOT NULL,
    notified BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_wellbeing_state_changes_notification_event UNIQUE (notification_event_id),
    CONSTRAINT ck_wellbeing_state_changes_previous
        CHECK (previous_state IS NULL OR previous_state IN ('TRISTE', 'NEUTRO', 'FELIZ')),
    CONSTRAINT ck_wellbeing_state_changes_new CHECK (new_state IN ('TRISTE', 'NEUTRO', 'FELIZ'))
);

CREATE INDEX idx_wellbeing_state_changes_student_course
    ON wellbeing_state_changes (student_id, course_id, occurred_at DESC);

-- Profile message catalog: several variants per <STATE>.<COMPONENT> key, in Spanish.
-- "requires" is a JSON array of availability conditions evaluated before showing the variant.
CREATE TABLE wellbeing_message_templates (
    template_key VARCHAR(60) NOT NULL,
    variant INTEGER NOT NULL,
    body TEXT NOT NULL,
    requires TEXT NOT NULL DEFAULT '[]',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (template_key, variant)
);

-- Rotation memory: which variants were already shown, to avoid repeating the last ones.
CREATE TABLE wellbeing_messages_sent (
    id BIGSERIAL PRIMARY KEY,
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    template_key VARCHAR(60) NOT NULL,
    variant INTEGER NOT NULL,
    shown_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_wellbeing_messages_sent_rotation
    ON wellbeing_messages_sent (student_id, course_id, template_key, shown_at DESC);

-- Deferred recalculations: events mark the pair dirty and the dispatcher picks due rows, which groups
-- bursts of events into one calculation without keeping timers in memory.
CREATE TABLE wellbeing_recalculations (
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    due_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (student_id, course_id)
);

CREATE INDEX idx_wellbeing_recalculations_due ON wellbeing_recalculations (due_at);

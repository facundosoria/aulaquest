-- V1 baseline: the schema of the module as it was first modelled.
--
-- Note on the text columns: this baseline declared statement, error_message, failure_message,
-- message, description and content as oid, because that is how a @Lob String was mapped.
-- That mapping does not work with PostgreSQL: a large object cannot be read outside a
-- transaction and the read paths of this module run in autocommit, so every read of a
-- statement or a message failed. V3__lob_columns_to_text.sql converts those columns to text
-- and the entities map them with @JdbcTypeCode(SqlTypes.LONGVARCHAR).
-- Do not map a String as @Lob again.
CREATE TABLE languages (
    language_id varchar(36) NOT NULL,
    name varchar(30) NOT NULL,
    CONSTRAINT pk_languages PRIMARY KEY (language_id),
    CONSTRAINT uq_languages_name UNIQUE (name)
);

CREATE TABLE profiles (
    profile_id varchar(36) NOT NULL,
    name varchar(30) NOT NULL,
    sandbox_image_id varchar(255),
    language_id varchar(36) NOT NULL,
    version integer NOT NULL,
    is_active boolean NOT NULL,
    CONSTRAINT pk_profiles PRIMARY KEY (profile_id),
    CONSTRAINT fk_profiles_language FOREIGN KEY (language_id) REFERENCES languages (language_id)
);

CREATE TABLE challenge_types (
    challenge_type_id varchar(36) NOT NULL,
    profile_id varchar(36) NOT NULL,
    modification_datetime timestamp(6) with time zone NOT NULL,
    version integer NOT NULL,
    is_active boolean NOT NULL,
    allow_multifile boolean NOT NULL,
    CONSTRAINT pk_challenge_types PRIMARY KEY (challenge_type_id),
    CONSTRAINT fk_challenge_types_profile FOREIGN KEY (profile_id) REFERENCES profiles (profile_id)
);

CREATE TABLE practical_challenges (
    practical_challenge_id varchar(36) NOT NULL,
    challenge_id varchar(255),
    challenge_type_id varchar(36) NOT NULL,
    statement oid NOT NULL,
    repository_url varchar(255) NOT NULL,
    version_commit_sha varchar(255) NOT NULL,
    user_creator_id varchar(255),
    creation_datetime timestamp(6) with time zone NOT NULL,
    version integer NOT NULL,
    CONSTRAINT pk_practical_challenges PRIMARY KEY (practical_challenge_id),
    CONSTRAINT fk_practical_challenges_challenge_type FOREIGN KEY (challenge_type_id) REFERENCES challenge_types (challenge_type_id)
);

CREATE TABLE attempts (
    attempt_id varchar(36) NOT NULL,
    practical_challenge_id varchar(36) NOT NULL,
    repository_url varchar(255) NOT NULL,
    creation_datetime timestamp(6) with time zone NOT NULL,
    submission_datetime timestamp(6) with time zone,
    llm_conversation_id varchar(255),
    student_id varchar(255),
    CONSTRAINT pk_attempts PRIMARY KEY (attempt_id),
    CONSTRAINT fk_attempts_practical_challenge FOREIGN KEY (practical_challenge_id) REFERENCES practical_challenges (practical_challenge_id)
);

CREATE TABLE executions (
    execution_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    sandbox_execution_id varchar(255),
    type varchar(255) NOT NULL,
    status varchar(255) NOT NULL,
    status_code integer,
    ram_usage bigint,
    cpu_usage double precision,
    compilation_time bigint,
    execution_time bigint,
    creation_datetime timestamp(6) with time zone NOT NULL,
    cheating_suspected boolean NOT NULL,
    CONSTRAINT pk_executions PRIMARY KEY (execution_id),
    CONSTRAINT fk_executions_attempt FOREIGN KEY (attempt_id) REFERENCES attempts (attempt_id)
);

CREATE TABLE test_executions (
    test_execution_id uuid NOT NULL,
    execution_id uuid NOT NULL,
    test_classname varchar(70),
    test_method varchar(70),
    error_message oid,
    failure_message oid,
    time real,
    passed boolean NOT NULL,
    CONSTRAINT pk_test_executions PRIMARY KEY (test_execution_id),
    CONSTRAINT fk_test_executions_execution FOREIGN KEY (execution_id) REFERENCES executions (execution_id)
);

CREATE TABLE evaluation_profiles (
    evaluation_profile_id uuid NOT NULL,
    name varchar(255) NOT NULL,
    version integer NOT NULL,
    correctness_threshold double precision,
    is_active boolean NOT NULL,
    CONSTRAINT pk_evaluation_profiles PRIMARY KEY (evaluation_profile_id)
);

CREATE TABLE llm_corrections (
    llm_correction_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    llm_call_id varchar(255),
    score double precision,
    status varchar(255) NOT NULL,
    message oid,
    creation_datetime timestamp(6) with time zone NOT NULL,
    response_datetime timestamp(6) with time zone,
    CONSTRAINT pk_llm_corrections PRIMARY KEY (llm_correction_id),
    CONSTRAINT fk_llm_corrections_attempt FOREIGN KEY (attempt_id) REFERENCES attempts (attempt_id)
);

CREATE TABLE teacher_corrections (
    teacher_correction_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    creation_datetime timestamp(6) with time zone NOT NULL,
    version integer NOT NULL,
    description oid,
    user_id varchar(255),
    manual_score double precision,
    CONSTRAINT pk_teacher_corrections PRIMARY KEY (teacher_correction_id),
    CONSTRAINT fk_teacher_corrections_attempt FOREIGN KEY (attempt_id) REFERENCES attempts (attempt_id)
);

CREATE TABLE engine_corrections (
    engine_correction_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    execution_id uuid,
    evaluation_profile_id uuid NOT NULL,
    profile_version integer,
    engine_version varchar(255),
    status varchar(255) NOT NULL,
    quality integer NOT NULL,
    suggested_verdict varchar(255),
    approval_threshold double precision,
    creation_datetime timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_engine_corrections PRIMARY KEY (engine_correction_id),
    CONSTRAINT fk_engine_corrections_attempt FOREIGN KEY (attempt_id) REFERENCES attempts (attempt_id),
    CONSTRAINT fk_engine_corrections_execution FOREIGN KEY (execution_id) REFERENCES executions (execution_id),
    CONSTRAINT fk_engine_corrections_evaluation_profile FOREIGN KEY (evaluation_profile_id) REFERENCES evaluation_profiles (evaluation_profile_id)
);

CREATE TABLE profile_dimension_weights (
    profile_dimension_weight_id uuid NOT NULL,
    evaluation_profile_id uuid NOT NULL,
    dimension varchar(255) NOT NULL,
    weight integer NOT NULL,
    params jsonb,
    CONSTRAINT pk_profile_dimension_weights PRIMARY KEY (profile_dimension_weight_id),
    CONSTRAINT fk_profile_dimension_weights_profile FOREIGN KEY (evaluation_profile_id) REFERENCES evaluation_profiles (evaluation_profile_id)
);

CREATE TABLE correction_dimensions (
    correction_dimension_id uuid NOT NULL,
    engine_correction_id uuid NOT NULL,
    dimension varchar(255) NOT NULL,
    sub_score double precision,
    weight double precision,
    contribution double precision,
    source varchar(255),
    state varchar(255),
    evidence jsonb,
    CONSTRAINT pk_correction_dimensions PRIMARY KEY (correction_dimension_id),
    CONSTRAINT fk_correction_dimensions_engine_correction FOREIGN KEY (engine_correction_id) REFERENCES engine_corrections (engine_correction_id)
);

CREATE TABLE originality_alerts (
    originality_alert_id uuid NOT NULL,
    attempt_id varchar(36) NOT NULL,
    max_similarity double precision,
    threshold double precision,
    status varchar(255) NOT NULL,
    affects_quality boolean NOT NULL,
    resolved_by varchar(255),
    creation_datetime timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_originality_alerts PRIMARY KEY (originality_alert_id),
    CONSTRAINT fk_originality_alerts_attempt FOREIGN KEY (attempt_id) REFERENCES attempts (attempt_id)
);

CREATE TABLE attempt_drafts (
    attempt_id varchar(36) NOT NULL,
    content oid NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_attempt_drafts PRIMARY KEY (attempt_id)
);

-- Table owned by the temporary Engine stub (package enginestub); required by
-- the same JPA model, so it is part of the baseline until the real Engine
-- replaces the stub.
CREATE TABLE stub_engine_challenges (
    challenge_id varchar(36) NOT NULL,
    title varchar(255) NOT NULL,
    difficulty varchar(255) NOT NULL,
    CONSTRAINT pk_stub_engine_challenges PRIMARY KEY (challenge_id)
);

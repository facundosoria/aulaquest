CREATE TABLE student_profile_status (
    student_id UUID PRIMARY KEY,
    first_login_at TIMESTAMP WITH TIME ZONE,
    profile_completed BOOLEAN NOT NULL DEFAULT FALSE,
    tour_completed_at TIMESTAMP WITH TIME ZONE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_student_profile_status_active ON student_profile_status (active);

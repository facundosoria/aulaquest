-- The avatar is per student and per organization: the same student may belong to
-- different organizations and must not share the 3D customization between them.
ALTER TABLE student_global_avatar ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE student_global_avatar DROP CONSTRAINT uq_student_global_avatar_student;
ALTER TABLE student_global_avatar ADD CONSTRAINT uq_student_global_avatar_student
    UNIQUE (organization_id, student_id);

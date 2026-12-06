-- Pins the type-specific grading rule an attempt was started under. Additive and nullable: every attempt that
-- already exists, and every attempt of a challenge that is not bug fixing, keeps it empty and keeps being graded
-- exactly as before. No existing row is touched.
ALTER TABLE attempt_template_bindings ADD COLUMN type_rule_version integer;
ALTER TABLE attempt_template_bindings ADD CONSTRAINT ck_attempt_binding_type_rule_version
    CHECK (type_rule_version IS NULL OR type_rule_version >= 1);

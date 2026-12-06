ALTER TABLE engine_corrections ADD COLUMN evaluated_baseline_id uuid REFERENCES bug_fix_baselines(baseline_id);
CREATE INDEX ix_engine_corrections_baseline ON engine_corrections (evaluated_baseline_id);
ALTER TABLE bug_fix_baselines ADD COLUMN version BIGINT DEFAULT 0 NOT NULL;
ALTER TABLE attempt_template_bindings ADD COLUMN bug_fix_baseline_id uuid REFERENCES bug_fix_baselines(baseline_id);
CREATE INDEX ix_attempt_template_bindings_baseline ON attempt_template_bindings (bug_fix_baseline_id);
ALTER TABLE bug_fix_previews ADD COLUMN version BIGINT DEFAULT 0 NOT NULL;

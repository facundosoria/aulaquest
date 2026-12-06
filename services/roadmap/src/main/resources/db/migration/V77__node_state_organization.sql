ALTER TABLE completed_node ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_completed_node_organization_student ON completed_node (organization_id, student_id);

ALTER TABLE content_reading ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_content_reading_organization_student ON content_reading (organization_id, student_id);

ALTER TABLE node_unlock ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_node_unlock_organization_student ON node_unlock (organization_id, student_id);

ALTER TABLE node_edit_log ADD COLUMN organization_id UUID NOT NULL;
CREATE INDEX ix_node_edit_log_organization_node ON node_edit_log (organization_id, node_id);

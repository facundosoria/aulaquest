-- Foundation for the node configuration model: availability window on sections and nodes,
-- explicit retry / time limit on nodes, and the element type of every rule operand.
-- Until now the operand type was inherited from unlock_rule_group.owner_type through group_id.

ALTER TABLE section ADD COLUMN available_from TIMESTAMP WITH TIME ZONE;
ALTER TABLE section ADD COLUMN available_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE section ADD CONSTRAINT ck_section_availability_window
    CHECK (available_from IS NULL OR available_until IS NULL OR available_from < available_until);

ALTER TABLE node ADD COLUMN available_from TIMESTAMP WITH TIME ZONE;
ALTER TABLE node ADD COLUMN available_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE node ADD COLUMN allowed_retries INTEGER;
ALTER TABLE node ADD COLUMN time_limit_minutes INTEGER;
ALTER TABLE node ADD CONSTRAINT ck_node_availability_window
    CHECK (available_from IS NULL OR available_until IS NULL OR available_from < available_until);
ALTER TABLE node ADD CONSTRAINT ck_node_allowed_retries
    CHECK (allowed_retries IS NULL OR allowed_retries >= 0);
ALTER TABLE node ADD CONSTRAINT ck_node_time_limit_minutes
    CHECK (time_limit_minutes IS NULL OR time_limit_minutes >= 0);

-- A rule operand points to a node or a section. It used to be inferred from the owning
-- group, so existing rows are backfilled before the column becomes mandatory.
ALTER TABLE unlock_rule_operand ADD COLUMN element_type VARCHAR(16);
UPDATE unlock_rule_operand
SET element_type = (
    SELECT unlock_rule_group.owner_type
    FROM unlock_rule_group
    WHERE unlock_rule_group.id = unlock_rule_operand.group_id
);
ALTER TABLE unlock_rule_operand ALTER COLUMN element_type SET NOT NULL;
ALTER TABLE unlock_rule_operand ADD CONSTRAINT ck_unlock_rule_operand_element_type
    CHECK (element_type IN ('NODE', 'SECTION'));

ALTER TABLE completed_node
    ADD COLUMN entered_via_cross_unit_exception BOOLEAN NOT NULL DEFAULT FALSE;

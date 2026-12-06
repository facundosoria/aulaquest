-- Bounded, server-generated names of the facts that changed between preparing and persisting an attempt
-- binding, so the waiting caller can be told which one moved. Additive and nullable: every row written
-- before this migration keeps both the code and the field list empty.
ALTER TABLE attempts ADD COLUMN provisioning_error_fields varchar(255);

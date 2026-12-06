-- Frozen effective AI tutor permission sent to Tema 05 during practical workspace provisioning.
-- Null means the attempt is legacy, theoretical, recovery, or has not frozen its practical tutor state yet.
ALTER TABLE attempt ADD COLUMN tutor_enabled BOOLEAN NULL;

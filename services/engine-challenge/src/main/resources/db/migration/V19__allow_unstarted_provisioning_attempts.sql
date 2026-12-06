-- A provisioning attempt has not started its timer until Tema 05 confirms its workspace.
ALTER TABLE attempt ALTER COLUMN started_at DROP NOT NULL;

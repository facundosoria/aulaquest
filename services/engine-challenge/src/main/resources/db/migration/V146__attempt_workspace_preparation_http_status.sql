-- HTTP status of the Tema 05 problem behind the latest practical workspace provisioning failure.
-- Only a validated 4xx problem sets it; the code itself is workspace_preparation_error (V56).

ALTER TABLE attempt
    ADD COLUMN workspace_preparation_http_status INTEGER NULL;

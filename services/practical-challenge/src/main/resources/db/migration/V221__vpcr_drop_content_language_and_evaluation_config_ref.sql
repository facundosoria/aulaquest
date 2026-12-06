-- The VPCR authoring contract no longer carries the content language or the evaluation
-- configuration reference: the service stopped mapping, reading and writing both columns
-- when it removed them from the request, response and validation contracts. The columns
-- are dropped so the schema matches the contract; the rows keep their title, statement,
-- programming language, pull-request metadata and conventions.
ALTER TABLE vpcr_content_version DROP CONSTRAINT IF EXISTS ck_vpcr_version_content_language;
ALTER TABLE vpcr_content_version DROP COLUMN IF EXISTS content_language;
ALTER TABLE vpcr_content_version DROP COLUMN IF EXISTS evaluation_config_ref;

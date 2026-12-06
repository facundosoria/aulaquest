-- Hibernate maps the String content hashes to VARCHAR(64); keep the schema in
-- sync so ddl-auto=validate works against a Flyway-migrated database.
ALTER TABLE vpcr_content ALTER COLUMN content_hash TYPE VARCHAR(64);
ALTER TABLE vpcr_content_version ALTER COLUMN content_hash TYPE VARCHAR(64);
ALTER TABLE vpcr_submission ALTER COLUMN content_hash TYPE VARCHAR(64);

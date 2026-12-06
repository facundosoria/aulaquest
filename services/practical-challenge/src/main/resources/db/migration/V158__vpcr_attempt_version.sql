ALTER TABLE attempts ADD COLUMN vpcr_content_version_id UUID;

ALTER TABLE attempts ADD CONSTRAINT fk_attempt_vpcr_content_version
    FOREIGN KEY (vpcr_content_version_id) REFERENCES vpcr_content_version(id);

-- Drafts may be incomplete; READY validation remains responsible for requiring
-- the complete pull-request metadata before publication.
ALTER TABLE vpcr_content_version ALTER COLUMN language DROP NOT NULL;
ALTER TABLE vpcr_content_version ALTER COLUMN content_language DROP NOT NULL;
ALTER TABLE vpcr_content_version ALTER COLUMN pr_number DROP NOT NULL;
ALTER TABLE vpcr_content_version ALTER COLUMN pr_title DROP NOT NULL;
ALTER TABLE vpcr_content_version ALTER COLUMN pr_description DROP NOT NULL;
ALTER TABLE vpcr_content_version ALTER COLUMN pr_author DROP NOT NULL;
ALTER TABLE vpcr_content_version ALTER COLUMN pr_state DROP NOT NULL;
ALTER TABLE vpcr_content_version ALTER COLUMN pr_head_branch DROP NOT NULL;
ALTER TABLE vpcr_content_version ALTER COLUMN pr_base_branch DROP NOT NULL;

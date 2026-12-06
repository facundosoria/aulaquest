-- Additive: a professor keeps named, private, reusable grading plan documents ("templates"). Applying one
-- copies its document into the editor draft, so nothing references this table: plan versions stay per
-- challenge and immutable, and a template can be renamed, edited or deleted freely (hard delete).
-- The document is stored like grading_plan_versions.document_content (normalized JSON text).
-- The name is unique per professor ignoring case (PostgreSQL expression index).
CREATE TABLE grading_plan_templates (
    template_id uuid PRIMARY KEY,
    owner_professor_id varchar(255) NOT NULL,
    name varchar(100) NOT NULL CHECK (length(btrim(name)) > 0),
    language varchar(32) NOT NULL,
    document_content text NOT NULL,
    created_at timestamp with time zone NOT NULL,
    updated_at timestamp with time zone NOT NULL
);
CREATE INDEX ix_grading_plan_templates_owner ON grading_plan_templates (owner_professor_id, updated_at DESC);
CREATE UNIQUE INDEX uq_grading_plan_template_name ON grading_plan_templates (owner_professor_id, lower(name));

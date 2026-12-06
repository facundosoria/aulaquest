-- VPCR authoring supports every platform language. The original V157 constraint
-- was narrower than the platform catalog: it allowed SQL but not C#. Widen it
-- without rewriting data; NULL still passes, so incomplete drafts remain valid.
ALTER TABLE vpcr_content_version DROP CONSTRAINT ck_vpcr_version_language;

ALTER TABLE vpcr_content_version ADD CONSTRAINT ck_vpcr_version_language
    CHECK (language IN ('JAVA', 'JAVASCRIPT', 'TYPESCRIPT', 'CSHARP', 'SQL'));

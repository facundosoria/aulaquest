-- Manual publication of attempt results by a professor before an exam or challenge closes (#614).
ALTER TABLE attempt
    ADD COLUMN results_published_at TIMESTAMP NULL,
    ADD COLUMN results_published_by UUID NULL,
    ADD COLUMN results_published_reason VARCHAR(100) NULL;

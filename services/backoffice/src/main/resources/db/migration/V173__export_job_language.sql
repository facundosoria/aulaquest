-- V173: language of the texts around the table of an exported report.
--
-- The request of an export may name the language of the cover of the PDF and of the Excel (title,
-- description, labels, brand word, page footer, note): es, en or pt. The job keeps it, because the
-- file is written later by a worker that has no request. Jobs that already exist, and requests that
-- name none, are in Spanish, which is how every file has been written so far.

ALTER TABLE reporting.export_job
    ADD COLUMN language VARCHAR(5) NOT NULL DEFAULT 'es';

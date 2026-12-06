-- V50: Accounting (T08) also consumes PAR-16 and PAR-17 (issue #239).
--
-- Accounting deletes its audit tables (`<table>_audit` and `audit_entries` of archived cohorts)
-- when the academic retention expires: PAR-16 years after the course closes, with a warning to
-- the ADMIN PAR-17 days before (RF-NFR-10). It reads both through
-- GET /api/backoffice/parameters/{key}, like Users (T01) does.
--
-- Only the `consumers` metadata changes. The value, the version and the author of the current
-- value stay as they are, so there is no new history row and no administration.events message:
-- consumers keep reading the same version. The WHERE clause keeps it idempotent and leaves alone
-- a row already aligned by a later migration or by manual SQL.

UPDATE administration.global_parameter
SET consumers = 'T01, T08'
WHERE param_key IN ('PAR-16', 'PAR-17')
  AND consumers = 'T01';

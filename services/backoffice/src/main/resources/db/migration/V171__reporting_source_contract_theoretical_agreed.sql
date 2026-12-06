-- V171: the contract with Theoretical challenges (T04) for the cohort summary is agreed.
--
-- Theoretical challenges exposes GET /api/theoretical-challenge/courses/{course_cohort_id}/summary
-- (tpi-theoristcal-challenge#169, approved on 2026-11-02): pending answers to grade, how many are
-- due soon, the oldest pending one and the open appeals of a cohort. Counts only, never an answer.
-- The front reads it on demand for the cohort summary block; T04 publishes no event to the
-- Backoffice, so the theme is REST with no topic and no event types, and its card shows no freshness.
--
-- No metric of the dynamic report builder depends on T04, so the catalog does not change.
UPDATE reporting.source_contract
SET mechanism = 'REST',
    contract_status = 'AGREED',
    contract_version = 'v1'
WHERE source_team = 'T04';

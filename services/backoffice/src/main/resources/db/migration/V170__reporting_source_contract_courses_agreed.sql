-- V170: the contract with Courses (T02) for the survey summaries is agreed.
--
-- Courses publishes SURVEY_SUMMARY_CLOSED on courses.events when the survey of a cohort closes and
-- answered the open points of tpi-course#277: the course_id is the cohort, the producer is
-- tema-02-cursos, the survey is terminal (it never reopens) and the event_id is fixed per cohort, so
-- a replay is discarded as a duplicate. Counts only, never an individual answer.
--
-- The catalog of the dynamic report builder offers a metric of a CONTRACT rule only when its theme
-- is AGREED: this turns on the four survey metrics (CSAT satisfied and detractors, answers and
-- abstentions). They still need the survey ingestion enabled (INGESTION_T02_SURVEY_ENABLED) to have
-- data, and they stay hidden below PAR-18 or while the survey is open.
UPDATE reporting.source_contract
SET contract_status = 'AGREED',
    contract_version = 'v1',
    event_types = 'ROSTER_UPDATED,SURVEY_SUBMITTED,SURVEY_SUMMARY_CLOSED'
WHERE source_team = 'T02';

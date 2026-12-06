-- Drop triggers that record exact CURRENT_TIMESTAMP in audit tables for anonymous survey submissions and answers.
-- Anonymous submissions must not be correlatable with cohort_survey_participant_audit via microsecond audit timestamps.
DROP TRIGGER IF EXISTS trg_cohort_survey_submission_audit ON cohort_survey_submission;
DROP TRIGGER IF EXISTS trg_cohort_survey_answer_audit ON cohort_survey_answer;
DROP TABLE IF EXISTS cohort_survey_submission_audit;
DROP TABLE IF EXISTS cohort_survey_answer_audit;

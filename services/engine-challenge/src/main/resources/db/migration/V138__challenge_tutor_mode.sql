-- The challenge picks one AI tutor type as the default for every node that uses it. It replaces the
-- exam ceiling of V135, which stays readable (deprecated) for compatibility.
ALTER TABLE challenge_version
    ADD COLUMN tutor_mode VARCHAR(16) NULL;

-- A NONE ceiling meant no AI. The tutor model has no NONE value: AI off is llm_allowed false, so those
-- versions are switched off (and lose the LLM complexity, which requires llm_allowed).
UPDATE challenge_version
SET llm_allowed = FALSE,
    llm_complexity = NULL,
    assessment_ai_ceiling = NULL
WHERE llm_allowed IS NOT FALSE
  AND assessment_ai_ceiling = 'NONE';

-- llm_allowed false: no tutor. Ceiling set: copy it. Ceiling unset on an llm-allowed version
-- (including a NULL llm_allowed, which reads as allowed): the socratic tutor, as practice always had.
UPDATE challenge_version
SET tutor_mode = COALESCE(assessment_ai_ceiling, 'SOCRATIC_TUTOR')
WHERE llm_allowed IS NOT FALSE;

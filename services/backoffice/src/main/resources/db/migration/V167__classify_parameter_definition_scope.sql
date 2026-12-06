-- V167: Classify the existing PAR definitions by owner of the value.
-- V166 left every definition as PLATFORM, which made all of them read-only for an
-- organization administrator. Only security, cost/load and shared-vocabulary
-- parameters stay platform-owned; every other PAR is configured per organization.
--   PAR-10  AI audit sampling          (cost)
--   PAR-11  anti-leak threshold        (security)
--   PAR-23  analytics read freshness   (load)
--   PAR-24  session timeout            (security)
--   PAR-27  trusted devices limit      (security)

UPDATE administration.parameter_definition
   SET scope = 'ORGANIZATION'
 WHERE param_key LIKE 'PAR-%'
   AND param_key NOT IN ('PAR-10', 'PAR-11', 'PAR-23', 'PAR-24', 'PAR-27');

-- V29: register where the LLM evaluation (T07) and practical challenge (T05) data arrive (08-T1).
--
-- V14 seeded both with no topic. T07 publishes on llm.events (Skill Hub llm-service-kafka-contract
-- v14) and the Backoffice reads only its scores from it. T05 has no domain topic: practice-service
-- publishes on challenges.events, next to the challenge engine, and is told apart by its producer;
-- its event types are not agreed yet (C5). The contract status of both stays as it is: nothing is
-- signed. V14 is already applied everywhere, so it is completed here instead of being edited.

UPDATE reporting.source_contract
   SET topic = 'llm.events', event_types = 'SCORE_CALCULATED,SCORE_DEFERRED'
 WHERE source_team = 'T07';

UPDATE reporting.source_contract SET topic = 'challenges.events' WHERE source_team = 'T05';

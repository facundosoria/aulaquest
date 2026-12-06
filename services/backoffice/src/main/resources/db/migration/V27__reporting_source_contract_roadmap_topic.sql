-- V27: point the Roadmap (T10) read contract to its own topic.
--
-- V14 seeded T10 with sandbox.events, but the T11 topic catalog assigns that topic to
-- the Sandbox theme (T06). Roadmap publishes on roadmap.events, which T11 still has to
-- provision, so the registry shows the name Roadmap uses and its status stays IN_PROGRESS.
-- V14 is already applied everywhere, so it is corrected here instead of being edited.

UPDATE reporting.source_contract SET topic = 'roadmap.events' WHERE source_team = 'T10';

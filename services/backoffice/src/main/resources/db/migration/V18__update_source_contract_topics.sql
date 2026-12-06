-- V18: Update source_contract topics to canonical T11 v3 event catalog
UPDATE reporting.source_contract SET topic = 'courses.events' WHERE source_team = 'T02';
UPDATE reporting.source_contract SET topic = 'challenges.events' WHERE source_team = 'T03';
UPDATE reporting.source_contract SET topic = 'accounting.events' WHERE source_team = 'T08';

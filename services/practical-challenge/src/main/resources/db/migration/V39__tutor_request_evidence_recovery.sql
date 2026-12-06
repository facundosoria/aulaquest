-- Record request evidence after the metadata migration V38.
ALTER TABLE tutor_interactions
    ADD COLUMN request_evidence_recorded boolean NOT NULL DEFAULT false;

UPDATE tutor_interactions SET request_evidence_recorded = true
    WHERE outcome <> 'PENDING';

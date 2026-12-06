-- Requirements are frozen with the delivery: the evaluator must never grade against
-- text a teacher can still edit. Legacy attempts remain null and are not backfilled.
ALTER TABLE attempts ADD COLUMN frozen_statement text;
ALTER TABLE attempts ADD COLUMN frozen_language varchar(32);

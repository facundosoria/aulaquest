-- T08 declares itself as T08_ACCOUNTING in its parameter catalog (tpi-accounting#375): the owner
-- code and the Kafka key of PARAMETER_CATALOG_DECLARED are the same value, so the previous
-- T08_BANK code is replaced everywhere it was stored. PAR-12 moves with it.
UPDATE administration.parameter_definition
SET owner_microservice = 'T08_ACCOUNTING'
WHERE owner_microservice = 'T08_BANK';

UPDATE administration.parameter_capability
SET owner_microservice = 'T08_ACCOUNTING'
WHERE owner_microservice = 'T08_BANK';

UPDATE administration.parameter_catalog_snapshot
SET owner_microservice = 'T08_ACCOUNTING'
WHERE owner_microservice = 'T08_BANK';

-- Preserve every producer authorization already registered for T08. If a target row
-- already exists, remove only the old duplicate instead of losing the authorization set.
UPDATE administration.parameter_catalog_producer old_producer
SET owner_microservice = 'T08_ACCOUNTING'
WHERE old_producer.owner_microservice = 'T08_BANK'
  AND NOT EXISTS (
      SELECT 1
      FROM administration.parameter_catalog_producer new_producer
      WHERE new_producer.owner_microservice = 'T08_ACCOUNTING'
        AND new_producer.producer = old_producer.producer
  );

DELETE FROM administration.parameter_catalog_producer old_producer
WHERE old_producer.owner_microservice = 'T08_BANK';

INSERT INTO administration.parameter_catalog_producer (owner_microservice, producer) VALUES
    ('T08_ACCOUNTING', 'tema-08-accounting-service')
ON CONFLICT (owner_microservice, producer) DO NOTHING;

-- HU-15, T-15.4: la política de vidas reemplaza al booleano life_recovery.
-- STANDARD exige vidas libres; RECOVERY y LLM se inician sin vidas.
-- Solo los desafíos pueden tener una política distinta de STANDARD.
ALTER TABLE node ADD COLUMN lives_policy VARCHAR(10) NOT NULL DEFAULT 'STANDARD';
UPDATE node SET lives_policy = 'RECOVERY'
WHERE life_recovery = TRUE AND type IN ('THEORETICAL_CHALLENGE', 'PRACTICAL_CHALLENGE');
ALTER TABLE node DROP COLUMN life_recovery;

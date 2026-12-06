-- G09-HU05: campos academicos que definen la version del desafio.
-- Van en challenge_version (no en challenge) porque generan version nueva
-- al editarse (G09-HU06): umbral, reintentos, dificultad y obligatoriedad
-- son metadato de la version vigente, no del desafio como identidad.

ALTER TABLE challenge_version
    ADD COLUMN retries INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN approval_threshold INTEGER NOT NULL DEFAULT 60,
    ADD COLUMN mandatory BOOLEAN NOT NULL DEFAULT true;

ALTER TABLE challenge_version
    ADD CONSTRAINT chk_challenge_version_retries CHECK (retries BETWEEN 0 AND 3),
    ADD CONSTRAINT chk_challenge_version_threshold CHECK (approval_threshold BETWEEN 0 AND 100);

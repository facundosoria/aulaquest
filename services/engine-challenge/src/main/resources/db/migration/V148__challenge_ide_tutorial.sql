-- Un desafio puede ser el tutorial del IDE: se marca al crearlo y no se cambia despues.
-- Los existentes quedan en FALSE, asi que nada cambia para ellos.
ALTER TABLE challenge ADD COLUMN ide_tutorial BOOLEAN NOT NULL DEFAULT FALSE;

-- RF-CUR-06 reescrito: la columna de umbral ya no se mapea en ninguna
-- entidad. Se elimina para no dejar una columna muerta en el esquema.
ALTER TABLE section DROP COLUMN xp_threshold;

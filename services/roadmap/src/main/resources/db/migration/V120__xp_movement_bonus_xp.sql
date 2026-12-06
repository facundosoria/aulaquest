-- #518: parte del XP de cada movimiento que es bono (meta diaria), informada por el Motor en
-- resources.bonuses. Es un desglose, no un monto aparte: bonus_xp nunca supera el xp del movimiento, y por
-- intento la suma de bonus_xp sigue a la suma de xp (la reversión y la rectificación lo compensan).
-- Sin backfill: las filas existentes quedan en 0 (no se informó el desglose).
ALTER TABLE xp_movement ADD COLUMN bonus_xp BIGINT NOT NULL DEFAULT 0;

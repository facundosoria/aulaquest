-- Insignias por curso: el profesor puede pintar el ícono de su insignia con un metal
-- (bronce, plata, oro, platino, esmeralda o rubí). Es opcional: NULL deja los colores originales.
-- Se guarda la clave y no un color suelto, para que todos los cursos usen los mismos tonos.
ALTER TABLE badge ADD COLUMN icon_tier VARCHAR(20);
ALTER TABLE badge ADD CONSTRAINT ck_badge_icon_tier
    CHECK (icon_tier IS NULL OR icon_tier IN ('BRONZE', 'SILVER', 'GOLD', 'PLATINUM', 'EMERALD', 'RUBY'));

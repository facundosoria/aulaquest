-- PAR-01 admite claves de dificultad custom de hasta 32 caracteres.
-- La columna nació con 16 (V23) porque solo se guardaban las tres base.
ALTER TABLE node ALTER COLUMN difficulty TYPE VARCHAR(32);

-- Las claves del nodo pasan a ser las de PAR-01 (easy/medium/hard), no los nombres del enum.
UPDATE node
SET difficulty = CASE difficulty
    WHEN 'BASIC' THEN 'easy'
    WHEN 'MEDIUM' THEN 'medium'
    WHEN 'ADVANCED' THEN 'hard'
    ELSE difficulty
END
WHERE difficulty IS NOT NULL;

-- Un examen sin tiempo límite no se puede editar ni rendir. Los EXAM que ya
-- existan toman un default operativo de 24 horas; el profesor puede ajustarlo.
UPDATE node
SET time_limit_minutes = 1440
WHERE type = 'EXAM'
  AND (time_limit_minutes IS NULL OR time_limit_minutes <= 0);

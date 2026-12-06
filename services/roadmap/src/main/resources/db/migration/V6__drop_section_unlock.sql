-- RF-CUR-06 reescrito: el desbloqueo por umbral de XP no existe más.
-- La tabla section_unlock (V3) queda sin lectores ni escritores: se elimina.
-- Sin usuarios activos, no hay datos que migrar (D-08).
DROP TABLE IF EXISTS section_unlock;

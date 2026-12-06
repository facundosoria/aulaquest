-- Rectificacion con suba de target: el intento deja de pagar y el nodo se reabre
-- para que el alumno rehaga el desafio. La fila conserva el status que mando Motor
-- y se marca para que no cuente como la aprobacion vigente del intento.
ALTER TABLE xp_movement ADD COLUMN pending_redo BOOLEAN NOT NULL DEFAULT FALSE;

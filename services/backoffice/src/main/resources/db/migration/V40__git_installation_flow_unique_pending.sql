-- V40__git_installation_flow_unique_pending.sql
-- Exclusion unica de flujos de instalacion pendientes por scope (issue #199).
-- Impide que existan dos flujos pendientes simultaneos para GLOBAL_REPOSITORY.

-- 1. Marcar flujos pendientes ya expirados como consumidos para sanear el estado
UPDATE administration.git_installation_flow
SET consumed_at = CURRENT_TIMESTAMP
WHERE consumed_at IS NULL AND expires_at <= CURRENT_TIMESTAMP;

-- 2. Eliminar el indice no unico anterior
DROP INDEX IF EXISTS administration.idx_git_installation_flow_pending;

-- 3. Crear el indice unico parcial que garantiza a lo sumo un flujo pendiente por scope
CREATE UNIQUE INDEX uq_git_installation_flow_pending
    ON administration.git_installation_flow (integration_scope)
    WHERE consumed_at IS NULL;

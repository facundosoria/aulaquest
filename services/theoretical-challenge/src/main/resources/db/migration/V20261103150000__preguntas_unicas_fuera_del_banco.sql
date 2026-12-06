-- V20261103150000: una pregunta unica de un cuestionario no entra al listado del banco.
--
-- Hasta ahora toda pregunta creada con POST /items era del banco. El compositor del front crea
-- "preguntas unicas" que solo sirven en su desafio: se guardan igual como item (el cuestionario
-- compone sobre items), pero no se listan en el banco. Las existentes siguen en el banco.
ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS in_bank BOOLEAN NOT NULL DEFAULT TRUE;

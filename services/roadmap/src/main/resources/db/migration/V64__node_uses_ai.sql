-- Marca por nodo de que se apoya en IA. La enciende el profesor desde el editor
-- (PATCH /nodes/{nodeId}/ai); nace apagada para no cambiar lo que ya está guardado.
ALTER TABLE node
    ADD COLUMN uses_ai BOOLEAN NOT NULL DEFAULT FALSE;

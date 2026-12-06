-- HU-04, T-04.1: el nodo de contenido guarda qué material de Courses muestra.
-- Sin FK: el material es de otro servicio. NULL = nodo sin material vinculado.
ALTER TABLE node ADD COLUMN content_id UUID;

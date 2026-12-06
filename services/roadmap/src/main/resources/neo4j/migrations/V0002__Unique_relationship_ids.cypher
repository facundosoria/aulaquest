// T-18.1: las aristas que el profesor ve y borra desde el front (T-65.5) tienen
// id propio, y tampoco se puede repetir. Neo4j 5 Community admite unicidad
// sobre propiedades de relaciones.
CREATE CONSTRAINT operand_id_unique IF NOT EXISTS FOR ()-[o:HAS_OPERAND]-() REQUIRE o.id IS UNIQUE;
CREATE CONSTRAINT recommends_id_unique IF NOT EXISTS FOR ()-[r:RECOMMENDS]-() REQUIRE r.id IS UNIQUE;
CREATE CONSTRAINT belongs_to_id_unique IF NOT EXISTS FOR ()-[r:BELONGS_TO]-() REQUIRE r.id IS UNIQUE;
CREATE CONSTRAINT related_to_id_unique IF NOT EXISTS FOR ()-[r:RELATED_TO]-() REQUIRE r.id IS UNIQUE;
CREATE CONSTRAINT part_of_id_unique IF NOT EXISTS FOR ()-[r:PART_OF]-() REQUIRE r.id IS UNIQUE;

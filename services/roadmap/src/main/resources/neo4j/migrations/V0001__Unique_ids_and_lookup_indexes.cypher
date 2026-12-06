// T-18.1: esquema de la estructura del roadmap (docs/T-16-4-MODELO-GRAFO.md).
// Los ids los genera la aplicación y son los mismos que en Postgres: la base
// garantiza que no se repitan por etiqueta.
CREATE CONSTRAINT roadmap_id_unique IF NOT EXISTS FOR (r:Roadmap) REQUIRE r.id IS UNIQUE;
CREATE CONSTRAINT section_id_unique IF NOT EXISTS FOR (s:Section) REQUIRE s.id IS UNIQUE;
CREATE CONSTRAINT node_id_unique IF NOT EXISTS FOR (n:Node) REQUIRE n.id IS UNIQUE;
CREATE CONSTRAINT rule_id_unique IF NOT EXISTS FOR (r:Rule) REQUIRE r.id IS UNIQUE;

// Las rutas por curso resuelven el roadmap principal de la cohorte.
CREATE INDEX roadmap_course_cohort IF NOT EXISTS FOR (r:Roadmap) ON (r.courseCohortId);
// El sync de secciones de Courses (HU-36) busca por la sección de origen.
CREATE INDEX section_course_section IF NOT EXISTS FOR (s:Section) ON (s.courseSectionId);
// Los filtros por tipo de nodo (desafíos, inicio y fin) del gate y del editor.
CREATE INDEX node_type IF NOT EXISTS FOR (n:Node) ON (n.type);

// Roadmap de ejemplo con el modelo de docs/T-16-4-MODELO-GRAFO.md (T-16.1).
// Se puede pegar entero en Neo4j Browser (http://localhost:7474) o correr con
// docker/neo4j/verificar-neo4j.sh. Todos los ids empiezan con "ejemplo-": la primera
// sentencia borra solo esos datos, así que correrlo de nuevo deja el mismo grafo.

MATCH (x) WHERE x.id STARTS WITH 'ejemplo-' DETACH DELETE x;

// Una sección con inicio, contenido, dos quizzes (uno con IA), un ejercicio y fin.
CREATE (r:Roadmap {id: 'ejemplo-r1', courseCohortId: 'ejemplo-c1', primary: true, archived: false,
                   hiddenRelationTypes: [], createdAt: datetime()})
CREATE (s:Section {id: 'ejemplo-s1', name: 'Unidad 1', sortOrder: 1, createdAt: datetime()})
CREATE (st:Node {id: 'ejemplo-n0', type: 'START', name: 'Bienvenidos', sortOrder: 0, mandatory: false,
                 livesPolicy: 'STANDARD', available: true, createdAt: datetime()})
CREATE (a:Node {id: 'ejemplo-n1', type: 'CONTENT', name: 'Variables', sortOrder: 1, mandatory: true,
                livesPolicy: 'STANDARD', available: true, createdAt: datetime()})
CREATE (b:Node {id: 'ejemplo-n2', type: 'THEORETICAL_CHALLENGE', name: 'Quiz de variables', sortOrder: 2,
                mandatory: true, livesPolicy: 'STANDARD', available: true, createdAt: datetime()})
CREATE (c:Node {id: 'ejemplo-n3', type: 'THEORETICAL_CHALLENGE', name: 'Quiz con IA', sortOrder: 3,
                mandatory: false, livesPolicy: 'LLM', available: true, createdAt: datetime()})
CREATE (e:Node {id: 'ejemplo-n4', type: 'PRACTICAL_CHALLENGE', name: 'Ejercicio integrador', sortOrder: 4,
                mandatory: true, livesPolicy: 'STANDARD', available: true, createdAt: datetime()})
CREATE (en:Node {id: 'ejemplo-n5', type: 'END', name: 'Felicitaciones', sortOrder: 5, mandatory: false,
                 livesPolicy: 'STANDARD', available: true, createdAt: datetime()})
CREATE (r)-[:HAS_SECTION]->(s)
CREATE (s)-[:HAS_NODE]->(st), (s)-[:HAS_NODE]->(a), (s)-[:HAS_NODE]->(b),
       (s)-[:HAS_NODE]->(c), (s)-[:HAS_NODE]->(e), (s)-[:HAS_NODE]->(en)

// El ejercicio se desbloquea con «Variables y (Quiz de variables o Quiz con IA)» y 200 XP.
CREATE (e)-[:UNLOCKED_BY]->(r1:Rule {id: 'ejemplo-rule-n4', op: 'AND', minXp: 200, createdAt: datetime()})
CREATE (r1)-[:HAS_OPERAND {id: 'ejemplo-o1', visible: true, createdAt: datetime()}]->(a)
CREATE (r1)-[:HAS_OPERAND {id: 'ejemplo-o2', visible: true, createdAt: datetime()}]->
       (r2:Rule {id: 'ejemplo-rule-n4-or', op: 'OR', createdAt: datetime()})
CREATE (r2)-[:HAS_OPERAND {id: 'ejemplo-o3', visible: true, createdAt: datetime()}]->(b)
CREATE (r2)-[:HAS_OPERAND {id: 'ejemplo-o4', visible: true, createdAt: datetime()}]->(c)

// Relación informativa del catálogo: no afecta el desbloqueo.
CREATE (b)-[:RELATED_TO {id: 'ejemplo-x1', visible: true, createdAt: datetime()}]->(c);

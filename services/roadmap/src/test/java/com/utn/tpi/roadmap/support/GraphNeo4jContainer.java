package com.utn.tpi.roadmap.support;

import org.springframework.data.neo4j.core.Neo4jClient;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.neo4j.Neo4jContainer;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * Neo4j real para los tests del módulo graph (T-16.3), compartido por toda la
 * corrida: se levanta una sola vez y lo baja Testcontainers al terminar.
 * Misma imagen que {@code docker/docker-compose.yml}, para probar contra lo
 * mismo que corre local. Sin Docker no se levanta y los tests se saltan.
 */
public final class GraphNeo4jContainer {

    /** Imagen del compose local (T-16.1). */
    public static final String IMAGE = "neo4j:5.26-community";

    private static final String ADMIN_PASSWORD = "demo-fxevCBrq9W-test";

    private static Neo4jContainer container;

    private GraphNeo4jContainer() {
    }

    /** @return true si hay un Docker al que Testcontainers pueda conectarse */
    public static boolean dockerAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    /**
     * Apunta {@code spring.neo4j.*} al contenedor, levantándolo la primera vez.
     * Sin Docker no registra nada: el contexto arranca con la URI de
     * application.properties y los tests se saltan por su supuesto.
     * @param registry propiedades dinámicas del contexto de Spring
     */
    public static void register(DynamicPropertyRegistry registry) {
        if (!dockerAvailable()) {
            return;
        }
        Neo4jContainer neo4j = started();
        registry.add("spring.neo4j.uri", neo4j::getBoltUrl);
        registry.add("spring.neo4j.authentication.username", () -> "neo4j");
        registry.add("spring.neo4j.authentication.password", neo4j::getAdminPassword);
        // El perfil de test usa 100 ms para fallar rápido sin Neo4j; con el
        // contenedor real hace falta margen para el arranque y las consultas.
        registry.add("spring.neo4j.connection-timeout", () -> "5s");
        registry.add("spring.neo4j.pool.connection-acquisition-timeout", () -> "5s");
        // Lo mismo para la lectura (1 s en producción): la primera consulta al
        // contenedor recién levantado lo supera y se lee de Postgres, y los
        // tests que verifican la lectura desde Neo4j fallan por timing.
        registry.add("app.graph.resilience.timeout", () -> "30s");
        // Con Neo4j disponible, el esquema de neo4j/migrations se aplica al
        // arrancar el contexto, igual que en un entorno con Neo4j (T-18.1).
        registry.add("org.neo4j.migrations.enabled", () -> "true");
    }

    /**
     * Borra los datos del roadmap y conserva el historial de migraciones, para
     * que cada caso arranque con un grafo vacío pero con el esquema aplicado.
     *
     * <p>Primero las relaciones y después los nodos en lotes: un solo
     * {@code DETACH DELETE} de todo el grafo se traba con sus propios locks de
     * grupo ({@code NODE_RELATIONSHIP_GROUP_DELETE}) y falla por deadlock.</p>
     *
     * @param neo4j client of the test container
     */
    public static void emptyGraph(Neo4jClient neo4j) {
        neo4j.query("MATCH (a)-[r]->(b) "
                + "WHERE NOT a:__Neo4jMigration AND NOT b:__Neo4jMigration DELETE r").run();
        long deleted;
        do {
            deleted = neo4j.query("MATCH (n) WHERE NOT n:__Neo4jMigration "
                            + "WITH n LIMIT 500 DETACH DELETE n RETURN count(n)")
                    .fetchAs(Long.class).one().orElse(0L);
        } while (deleted > 0);
    }

    private static synchronized Neo4jContainer started() {
        if (container == null) {
            container = new Neo4jContainer(IMAGE).withAdminPassword(ADMIN_PASSWORD);
            container.start();
        }
        return container;
    }
}
